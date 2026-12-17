package com.harmonichq.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.harmonichq.ui.components.BackTopBar
import com.harmonichq.ui.components.CardRow
import com.harmonichq.ui.components.HarmonicCard
import com.harmonichq.ui.theme.HarmonicColors

/** What a connected service is doing, as Settings shows it on its row. */
sealed interface ServiceState {
    /** Harmonic has no part for it yet. Its row says so and opens nothing. */
    data object NotBuilt : ServiceState
    /** Working, or off by choice: grey. */
    data class Working(val text: String) : ServiceState
    /** It stopped: amber. */
    data class Stopped(val text: String) : ServiceState
}

/** The state of each service Settings lists. */
data class SettingsStatus(
    val dexcom: ServiceState = ServiceState.NotBuilt,
    val watch: ServiceState = ServiceState.NotBuilt,
    val tandemSource: ServiceState = ServiceState.NotBuilt,
)

private const val NotBuiltYet = "Not built yet"

/**
 * Settings, opened from the gear over any tab. Dexcom, Watch and Tandem Source with their state,
 * amber when one stops; Glossary; Send a problem report. None of them has a screen yet, so they
 * open nothing. ControlX2 stays until each of its screens is replaced.
 */
@Composable
fun SettingsPage(status: SettingsStatus, onBack: () -> Unit, onControlX2: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        BackTopBar("Settings", onBack)
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            HarmonicCard {
                Service("Dexcom", status.dexcom)
                Service("Watch", status.watch, divider = true)
                Service("Tandem Source", status.tandemSource, divider = true)
            }
            HarmonicCard {
                CardRow("Glossary", onClick = null, value = NotBuiltYet)
                CardRow("Send a problem report", onClick = null, value = NotBuiltYet, divider = true)
            }
            HarmonicCard {
                CardRow("ControlX2", onClick = onControlX2)
            }
        }
    }
}

@Composable
private fun Service(name: String, state: ServiceState, divider: Boolean = false) = when (state) {
    ServiceState.NotBuilt -> CardRow(name, onClick = null, value = NotBuiltYet, divider = divider)
    is ServiceState.Working -> CardRow(name, onClick = null, value = state.text, divider = divider)
    is ServiceState.Stopped -> CardRow(name, onClick = null, value = state.text, valueColor = HarmonicColors.Amber, divider = divider)
}
