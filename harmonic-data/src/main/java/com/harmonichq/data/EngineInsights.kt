package com.harmonichq.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.chaquo.python.PyException
import com.harmonichq.ui.insights.Acknowledgment
import com.harmonichq.ui.insights.Candidate
import com.harmonichq.ui.insights.InsightsAnswers
import com.harmonichq.ui.insights.InsightsLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.time.LocalDateTime

/**
 * Insights from the harmonic server's own routes on the phone (`harmonic_data/server.py`). It
 * opens on the answers it last read, saved beside the store, then reads again in the background:
 * when Insights asks ([refresh]), and after each write to the store while Harmonic is on screen.
 *
 * Each write goes through the server's own route, which keeps the follow-up rules: Snooze and
 * Restore are its guidance preferences, Done records a Plan, End Trial saves the Trial's verdicts.
 * The write shows in [answers] at once, as the engine will leave it, then Insights reads again.
 * A write the engine refuses (its card changed since it was drawn) records nothing, and the read
 * after it draws what the engine serves. One per process ([of]).
 */
class EngineInsights internal constructor(
    context: Context,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : InsightsLink {
    private val app = context.applicationContext
    private val saved get() = File(HarmonicData.storeFile(app).path + ".insights.json")
    private var held by mutableStateOf<InsightsJson.Read?>(null)
    private var opened = false
    private var writesMade = 0

    private val asks = Asks(scope) {
        if (!opened) {
            opened = true
            val last = withContext(Dispatchers.IO) { runCatching { InsightsJson.read(saved.readText()) }.getOrNull() }
            if (held == null) held = last
        }
        // A read a write crossed is from before it: the read the write asks for lands instead.
        val made = writesMade
        val json = HarmonicData.insights(app)
        if (writesMade != made) return@Asks
        held = InsightsJson.read(json)
        withContext(Dispatchers.IO) { saved.writeText(json) }
    }

    override val answers: InsightsAnswers? get() = held?.answers

    override fun refresh() = asks.ask()

    override fun snooze(subject: String) {
        val token = held?.tokens?.get(subject) ?: return
        write("snooze", subject, token) {
            it.copy(queued = false, setAside = true, decidedAt = EngineJson.time(LocalDateTime.now()))
        }
    }

    override fun restore(subject: String) = write("restore", subject) {
        it.copy(queued = it.admitted && it.acknowledgment?.state != "waiting", setAside = false, decidedAt = null)
    }

    override fun done(subject: String) {
        val token = held?.tokens?.get(subject) ?: return
        write("done", subject, token) { it.copy(queued = false, acknowledgment = Acknowledgment("waiting")) }
    }

    override fun endTrial(trialId: String) {
        held = held?.let { h ->
            InsightsJson.Read(
                h.answers.copy(changes = h.answers.changes.copy(activeId = null, activeKind = null, canFinishTrial = false)),
                h.tokens,
            )
        }
        send("end_trial", trialId)
    }

    /** Shows [change] on the [subject]'s candidate at once, then sends the write. */
    private fun write(name: String, subject: String, vararg rest: String, change: (Candidate) -> Candidate) {
        held = held?.let { h ->
            val candidates = h.answers.guidance.candidates.map { if (it.subject == subject) change(it) else it }
            InsightsJson.Read(h.answers.copy(guidance = h.answers.guidance.copy(candidates = candidates)), h.tokens)
        }
        send(name, subject, *rest)
    }

    private fun send(name: String, vararg args: String) {
        writesMade++
        scope.launch {
            try {
                HarmonicData.followUp(app, name, *args)
            } catch (e: PyException) {
                Timber.w(e, "Harmonic engine: %s was refused", name)
            }
            asks.ask()
        }
    }

    companion object {
        private var instance: EngineInsights? = null

        /** The process's one Insights: an activity created again gets the same answers. Call on the main thread. */
        fun of(context: Context): EngineInsights = instance ?: EngineInsights(context).also { instance = it }
    }
}
