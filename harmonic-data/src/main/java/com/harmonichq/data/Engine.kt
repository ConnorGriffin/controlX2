package com.harmonichq.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File

/**
 * The engine's answers on the phone (`harmonic_data/answers.py`), one computation at a time,
 * apart from the store's writer so a write never waits for an answer. Every answer is kept in
 * the engine's derived-results file beside the store, so the next start opens on it.
 */
internal class Engine(context: Context) {
    private val app = context.applicationContext
    private val answers by lazy { HarmonicData.python(app).getModule("harmonic_data.answers") }
    private val store: String get() = HarmonicData.storeFile(app).path

    suspend fun overview(saved: Boolean) = read { answers.callAttr("overview", store, saved).toString() }
    suspend fun status(saved: Boolean) = read { answers.callAttr("status", store, saved).toString() }
    suspend fun day(iso: String, saved: Boolean) = read { answers.callAttr("day", store, iso, saved).toString() }
    suspend fun navigator(month: String, saved: Boolean) = read { answers.callAttr("navigator", store, month, saved).toString() }

    private suspend fun read(call: () -> String): String = withContext(reader) {
        forgetOtherEngines(app)
        call()
    }

    companion object {
        @OptIn(ExperimentalCoroutinesApi::class)
        private val reader = Dispatchers.IO.limitedParallelism(1)
        private var checked = false

        /**
         * Answers saved by another engine version are deleted once per process. The engine
         * marks each saved answer with a hash of its own source files, but on the phone it
         * reads them from the app's package, where it cannot hash them, so its mark does not
         * change from one version to the next.
         */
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
 * Runs [compute] once per ask, never two at once: asks made while it runs become one more
 * run. It is asked once at start, and again after each write to the store while Harmonic is
 * on screen ([HarmonicData.onScreen]); a write made while Harmonic is away is computed when it
 * comes back.
 */
internal class Asks(scope: CoroutineScope, private val compute: suspend () -> Unit) {
    private val asks = Channel<Unit>(Channel.CONFLATED)

    init {
        ask()
        scope.launch {
            for (ask in asks) {
                try {
                    compute()
                } catch (e: Exception) {
                    Timber.e(e, "Harmonic engine: an answer failed")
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
}
