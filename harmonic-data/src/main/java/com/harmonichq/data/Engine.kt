package com.harmonichq.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.chaquo.python.Kwarg
import com.chaquo.python.PyObject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import timber.log.Timber
import java.io.File
import java.util.PriorityQueue

/**
 * The engine's answers on the phone (`harmonic_data/answers.py`). A saved answer is read at once,
 * beside any computation. Computations take [Turns], one at a time, lightest and most needed
 * first, apart from the store's writer so a write never waits for an answer. Every answer is
 * kept in the engine's derived-results file beside the store, so the next start opens on it.
 */
internal class Engine(context: Context) {
    private val app = context.applicationContext
    private val answers by lazy { HarmonicData.python(app).getModule("harmonic_data.answers") }
    private val store: String get() = HarmonicData.storeFile(app).path

    /** One answer, and whether it is for the store as it is now. */
    class Answer(val json: String, val current: Boolean)

    suspend fun overview(saved: Boolean) = read(Turns.OVERVIEW, saved) { answers.callAttr("overview", store, it) }
    suspend fun basal(days: Int, saved: Boolean) = read(Turns.basal(days), saved) { answers.callAttr("basal", store, days, it) }
    suspend fun status(saved: Boolean) = read(Turns.DAY_FRAME, saved) { answers.callAttr("status", store, it) }
    suspend fun day(iso: String, saved: Boolean) = read(Turns.DAY, saved) { answers.callAttr("day", store, iso, it) }
    suspend fun navigator(month: String, saved: Boolean) = read(Turns.MONTH, saved) { answers.callAttr("navigator", store, month, it) }

    private suspend fun read(turn: Int, saved: Boolean, call: (Kwarg) -> PyObject): Answer {
        val json = if (saved) {
            withContext(Dispatchers.IO) { forgetOtherEngines(app); call(Kwarg("saved", true)).toString() }
        } else {
            Turns.take(turn) { withContext(Dispatchers.IO) { forgetOtherEngines(app); call(Kwarg("saved", false)).toString() } }
        }
        val o = JSONObject(json)
        return Answer(o.get("answer").toString(), o.getBoolean("current"))
    }

    companion object {
        private var checked = false

        /**
         * Answers saved by another engine version are deleted once per process. The engine
         * marks each saved answer with a hash of its own source files, but on the phone it
         * reads them from the app's package, where it cannot hash them, so its mark does not
         * change from one version to the next.
         */
        @Synchronized
        private fun forgetOtherEngines(app: Context) {
            if (checked) return
            checked = true
            val prefs = app.getSharedPreferences("harmonic-data", Context.MODE_PRIVATE)
            if (prefs.getString("engineRef", null) == BuildConfig.HARMONIC_ENGINE_REF) return
            val saved = File(HarmonicData.storeFile(app).path + ".derived.sqlite")
            listOf("", "-wal", "-shm").forEach { File(saved.path + it).delete() }
            prefs.edit().putString("engineRef", BuildConfig.HARMONIC_ENGINE_REF).apply()
        }
    }
}

/**
 * The engine computes one answer at a time, and the waiting one with the lowest turn goes next.
 * The order is by cost and need, measured on Connor's S22 at 378 days: the Overview's light
 * pieces (about 20 s together before sharing their read), Day's frame, the day open on Day
 * (8 s) and its picker, each window's basal analysis (up to 16 s for 90 days), then Insights.
 */
internal object Turns {
    const val OVERVIEW = 0
    const val DAY_FRAME = 1
    const val DAY = 2
    const val MONTH = 3
    fun basal(days: Int) = when (days) { 14 -> 4; 30 -> 5; else -> 7 }
    const val INSIGHTS = 6

    private class Waiting(val turn: Int, val order: Long, val go: CompletableDeferred<Unit>)

    private val waiting = PriorityQueue<Waiting>(compareBy<Waiting>({ it.turn }, { it.order }))
    private var busy = false
    private var asked = 0L

    suspend fun <T> take(turn: Int, compute: suspend () -> T): T {
        val go = CompletableDeferred<Unit>()
        synchronized(this) {
            if (busy) waiting.add(Waiting(turn, asked++, go)) else {
                busy = true
                go.complete(Unit)
            }
        }
        go.await()
        try {
            return compute()
        } finally {
            synchronized(this) {
                val next = waiting.poll()
                if (next == null) busy = false else next.go.complete(Unit)
            }
        }
    }
}

/**
 * Runs [compute] once per ask, never two at once: asks made while it runs become one more
 * run. A run that fails is asked again on its own, later each time, until one succeeds. It is asked once at start, and again after each write to the store while Harmonic is
 * on screen ([HarmonicData.onScreen]); a write made while Harmonic is away is computed when it
 * comes back.
 */
internal class Asks(private val scope: CoroutineScope, private val compute: suspend () -> Unit) {
    private val asks = Channel<Unit>(Channel.CONFLATED)
    private var retryMs = FIRST_RETRY_MS
    private var retry: Job? = null

    init {
        ask()
        scope.launch {
            for (ask in asks) {
                retry?.cancel()
                try {
                    compute()
                    retryMs = FIRST_RETRY_MS
                } catch (e: Exception) {
                    // A failed answer is asked again: after 5 s, then twice as long each time, up to 5 minutes.
                    Timber.e(e, "Harmonic engine: an answer failed; asking again in %d s", retryMs / 1000)
                    val wait = retryMs
                    retryMs = minOf(retryMs * 2, MAX_RETRY_MS)
                    retry = scope.launch {
                        delay(wait)
                        ask()
                    }
                }
            }
        }
        scope.launch {
            combine(HarmonicData.writes, HarmonicData.onScreen) { writes, shown -> writes.takeIf { shown } }
                .filterNotNull().distinctUntilChanged().collect { ask() }
        }
    }

    fun ask() {
        asks.trySend(Unit)
    }

    private companion object {
        const val FIRST_RETRY_MS = 5_000L
        const val MAX_RETRY_MS = 300_000L
    }
}

/**
 * One answer a screen holds, as Compose state: its last value, and whether it is for the store as
 * it is now. A value that lands replaces the held one; a saved value with nothing in it does not.
 */
internal class Held<T : Any> {
    var value by mutableStateOf<T?>(null)
        private set
    private var currentAt by mutableStateOf<Long?>(null)
    private var latest by mutableStateOf(0L)

    /** Whether the held value was computed for the store after its last write. */
    val current: Boolean get() = value != null && currentAt == latest

    /** The store has had [writes] writes: a value from before them is older. */
    fun asked(writes: Long) {
        latest = maxOf(latest, writes)
    }

    /** Shows a write at once, as the engine will leave it; the read after it says whether it held. */
    fun change(write: (T) -> T) {
        value = value?.let(write)
    }

    /** [answer], read once the store had [writes] writes, replaces the held value when it holds one. */
    fun land(answer: Engine.Answer, writes: Long, read: (String) -> T?) {
        asked(writes)
        val landed = read(answer.json) ?: return
        value = landed
        currentAt = if (answer.current) writes else null
    }
}
