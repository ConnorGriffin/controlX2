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
import com.harmonichq.ui.components.Tab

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

    suspend fun overview(saved: Boolean) = read(Turns.OVERVIEW, saved) { answers.callAttr("overview", store, it) }!!
    /** A window's basal analysis; null when its turn came after Overview closed ([Turns.Piece.onlyWhileOpen]). */
    suspend fun basal(days: Int, saved: Boolean) = read(Turns.basal(days), saved) { answers.callAttr("basal", store, days, it) }
    suspend fun status(saved: Boolean) = read(Turns.DAY_FRAME, saved) { answers.callAttr("status", store, it) }!!
    suspend fun day(iso: String, saved: Boolean) = read(Turns.DAY, saved) { answers.callAttr("day", store, iso, it) }!!
    suspend fun navigator(month: String, saved: Boolean) = read(Turns.MONTH, saved) { answers.callAttr("navigator", store, month, it) }!!

    private suspend fun read(piece: Turns.Piece, saved: Boolean, call: (Kwarg) -> PyObject): Answer? {
        val json = if (saved) {
            withContext(Dispatchers.IO) { forgetOtherEngines(app); call(Kwarg("saved", true)).toString() }
        } else {
            Turns.take(piece) { withContext(Dispatchers.IO) { forgetOtherEngines(app); call(Kwarg("saved", false)).toString() } } ?: return null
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
            // Days and months the phone keeps by the rows they read (answers.py's KEPT_SUFFIX).
            listOf("", "-journal").forEach { File(HarmonicData.storeFile(app).path + ".kept.sqlite" + it).delete() }
            prefs.edit().putString("engineRef", BuildConfig.HARMONIC_ENGINE_REF).apply()
        }
    }
}

/**
 * The engine computes one piece at a time. When one ends, the next is a waiting piece of the tab
 * on screen ([open]), if any, so the open tab goes first at the next piece boundary; among those
 * (or, with none, among all) the lowest turn goes first. The turns are by cost and need, measured
 * on Connor's S22 at 378 days: the Overview's light pieces (about 20 s together before sharing
 * their read), Day's frame, the day open on Day (8 s) and its picker, the 14- and 30-day basal
 * analyses, Insights, then the 90-day basal analysis (up to 16 s, far longer on a memory-tight
 * phone). That last one runs only while Overview is open, so it never holds up another tab's
 * piece: its turn is skipped when Overview has closed by then. A long piece ([handOver]) also
 * gives the engine to a piece that goes first at each boundary inside it, so Insights' read never
 * holds up the open tab or the Overview's light pieces.
 *
 * Each piece logs when it starts, how long it waited and how long it took; never its values.
 */
internal object Turns {
    /** One kind of piece: its name in the log, the tab it is for, and its turn. */
    class Piece(val name: String, val tab: Tab, val turn: Int, val onlyWhileOpen: Boolean = false)

    val OVERVIEW = Piece("Overview's light pieces", Tab.Overview, 0)
    val DAY_FRAME = Piece("Day's frame", Tab.Day, 1)
    val DAY = Piece("Day's open day", Tab.Day, 2)
    val MONTH = Piece("Day's picker month", Tab.Day, 3)
    private val BASAL_14 = Piece("Overview's 14-day basal", Tab.Overview, 4)
    private val BASAL_30 = Piece("Overview's 30-day basal", Tab.Overview, 5)
    val INSIGHTS = Piece("Insights", Tab.Insights, 6)
    private val BASAL_90 = Piece("Overview's 90-day basal", Tab.Overview, 7, onlyWhileOpen = true)
    fun basal(days: Int) = when (days) { 14 -> BASAL_14; 30 -> BASAL_30; else -> BASAL_90 }

    private class Waiting(val piece: Piece, val order: Long, val since: Long, val go: CompletableDeferred<Boolean>)

    private val waiting = mutableListOf<Waiting>()
    private var running: Waiting? = null
    private var asked = 0L

    /** The tab on screen: its pieces go first. Null while no tab of the engine's is open. */
    @Volatile
    var open: Tab? = null
        set(tab) {
            field = tab
            Timber.i("Harmonic engine: %s is open", tab?.name ?: "no engine tab")
        }

    /**
     * Runs [compute] as one [piece] in its turn. Null, with nothing computed, when the piece runs
     * only while its tab is open and the tab has closed by its turn.
     */
    suspend fun <T> take(piece: Piece, compute: suspend () -> T): T? {
        val since = System.currentTimeMillis()
        val go = CompletableDeferred<Boolean>()
        synchronized(this) {
            waiting.add(Waiting(piece, asked++, since, go))
            if (running == null) next()
        }
        if (!go.await()) return null
        val start = System.currentTimeMillis()
        Timber.i("Harmonic engine: %s started after waiting %d ms", piece.name, start - since)
        var ok = false
        try {
            return compute().also { ok = true }
        } finally {
            Timber.i("Harmonic engine: %s %s after %d ms", piece.name, if (ok) "ended" else "failed", System.currentTimeMillis() - start)
            synchronized(this) { next() }
        }
    }

    /**
     * Called by the running [piece] at a boundary inside it: when a waiting piece goes before it,
     * the engine computes that one first and [piece] goes on in its turn. For a piece that runs
     * whatever tab is open.
     */
    suspend fun handOver(piece: Piece) {
        val again = CompletableDeferred<Boolean>()
        val to = synchronized(this) {
            val self = running ?: return
            val order = order()
            val first = waiting.minWithOrNull(order) ?: return
            if (order.compare(first, self) > 0) return
            waiting.add(Waiting(piece, self.order, self.since, again))
            next()
            running?.piece
        }
        Timber.i("Harmonic engine: %s handed the engine to %s", piece.name, to?.name)
        again.await()
    }

    /** The open tab's pieces first, then by turn, then by when they were asked. */
    private fun order(): Comparator<Waiting> {
        val tab = open
        return compareBy({ it.piece.tab != tab }, { it.piece.turn }, { it.order })
    }

    /** Starts the next piece, skipping those whose tab has closed; none waiting leaves the engine idle. */
    private fun next() {
        running = null
        while (waiting.isNotEmpty()) {
            val first = waiting.minWith(order())
            waiting.remove(first)
            if (first.piece.onlyWhileOpen && first.piece.tab != open) {
                Timber.i("Harmonic engine: %s skipped; %s is closed", first.piece.name, first.piece.tab.name)
                first.go.complete(false)
                continue
            }
            running = first
            first.go.complete(true)
            return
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
