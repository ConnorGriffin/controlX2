package com.harmonichq.data

import android.content.Context
import androidx.compose.runtime.mutableStateMapOf
import com.harmonichq.ui.overview.OverviewAnswer
import com.harmonichq.ui.overview.OverviewLink
import com.harmonichq.ui.overview.Window
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Overview from the engine on the phone. It opens on the answers saved by the last
 * computation, then computes all three windows again in the background: when Overview asks
 * ([refresh]), and after each write to the store while Harmonic is on screen. Each window keeps
 * its last answer until the new one lands. One per process ([of]).
 */
class EngineOverview internal constructor(
    context: Context,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : OverviewLink {
    private val engine = Engine(context)
    private val answers = mutableStateMapOf<Window, OverviewAnswer>()
    private var opened = false

    private val asks = Asks(scope) {
        if (!opened) {
            opened = true
            answers.putAll(EngineJson.overview(engine.overview(saved = true)))
        }
        answers.putAll(EngineJson.overview(engine.overview(saved = false)))
    }

    override fun answer(window: Window): OverviewAnswer? = answers[window]

    override fun refresh() = asks.ask()

    companion object {
        private var instance: EngineOverview? = null

        /** The process's one Overview: an activity created again gets the same answers. Call on the main thread. */
        fun of(context: Context): EngineOverview = instance ?: EngineOverview(context).also { instance = it }
    }
}
