package com.harmonichq.data

import android.content.Context
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import com.harmonichq.ui.overview.BasalSlot
import com.harmonichq.ui.overview.OverviewAnswer
import com.harmonichq.ui.overview.OverviewLink
import com.harmonichq.ui.overview.Window
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Overview from the engine on the phone. It opens on the answers saved by the last computation,
 * read at once, then computes them again in the background: when Overview asks ([refresh]), and
 * after each write to the store while Harmonic is on screen. The light pieces of all three windows
 * (outcomes, glucose profile, Meal size, insulin) come first; each window's basal analysis, the
 * costliest piece, comes after them and after Day; the 90-day one only while Overview is open. Each piece keeps its last answer until its new
 * one lands, and [updating] says while any is older than the store. One per process ([of]).
 */
class EngineOverview internal constructor(
    context: Context,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : OverviewLink {
    private val engine = Engine(context)
    private val light = Held<Map<Window, OverviewAnswer>>()
    private val basal = Window.entries.associateWith { Held<List<BasalSlot>>() }
    private var opened = false

    private val asks = Asks(scope) {
        val since = HarmonicData.writes.value
        if (!opened) {
            opened = true
            light.land(engine.overview(saved = true), since) { EngineJson.overview(it) }
            basal.forEach { (w, held) -> held.land(engine.basal(w.days, saved = true)!!, since) { EngineJson.basal(it) } }
        }
        light.asked(since)
        basal.values.forEach { it.asked(since) }
        light.land(engine.overview(saved = false), since) { EngineJson.overview(it) }
        // The 90-day analysis computes only while Overview is open (Turns); skipped, it stays older.
        basal.forEach { (w, held) -> engine.basal(w.days, saved = false)?.let { held.land(it, since) { EngineJson.basal(it) } } }
    }

    override fun answer(window: Window): OverviewAnswer? =
        light.value?.get(window)?.let { it.copy(basal = basal.getValue(window).value ?: emptyList()) }

    override val updating: Boolean by derivedStateOf { !light.current || basal.values.any { !it.current } }

    override fun refresh() = asks.ask()

    companion object {
        private var instance: EngineOverview? = null

        /** The process's one Overview: an activity created again gets the same answers. Call on the main thread. */
        fun of(context: Context): EngineOverview = instance ?: EngineOverview(context).also { instance = it }
    }
}
