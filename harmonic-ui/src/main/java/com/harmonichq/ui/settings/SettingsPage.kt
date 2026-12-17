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
    /** Working, or off by choice: grey. */
    data class Working(val text: String) : ServiceState
    /** It stopped: amber. */
    data class Stopped(val text: String) : ServiceState
}

/**
 * The state of each service Settings lists. A service left null is not wired up yet, and its row is
 * hidden. Dexcom's and Tandem Source's rows are read from their accounts instead.
 */
data class SettingsStatus(
    val watch: ServiceState? = null,
)

/**
 * Settings, opened from the gear over any tab. Dexcom, Watch and Tandem Source with their state,
 * amber when one stops; Glossary; Send a problem report. ControlX2 stays until each of its
 * screens is replaced. Dexcom's row, shown when [dexcom] is not null, opens the Dexcom page;
 * Tandem Source's, shown when [tandemSource] is not null, opens the Tandem Source page.
 */
@Composable
fun SettingsPage(
    status: SettingsStatus,
    onBack: () -> Unit,
    dexcom: ServiceState? = null,
    onDexcom: () -> Unit = {},
    tandemSource: ServiceState? = null,
    onTandemSource: () -> Unit = {},
    onGlossary: () -> Unit,
    onProblemReport: () -> Unit,
    onControlX2: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        BackTopBar("Settings", onBack)
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val services = listOfNotNull(
                dexcom?.let { Triple("Dexcom", it, onDexcom) },
                status.watch?.let { Triple("Watch", it, null) },
                tandemSource?.let { Triple("Tandem Source", it, onTandemSource) },
            )
            if (services.isNotEmpty()) {
                HarmonicCard {
                    services.forEachIndexed { i, (name, state, open) -> Service(name, state, open, divider = i > 0) }
                }
            }
            HarmonicCard {
                CardRow("Glossary", onClick = onGlossary)
                CardRow("Send a problem report", onClick = onProblemReport, divider = true)
            }
            HarmonicCard {
                CardRow("ControlX2", onClick = onControlX2)
            }
        }
    }
}

@Composable
private fun Service(name: String, state: ServiceState, onClick: (() -> Unit)?, divider: Boolean) = when (state) {
    is ServiceState.Working -> CardRow(name, onClick = onClick, value = state.text, divider = divider)
    is ServiceState.Stopped -> CardRow(name, onClick = onClick, value = state.text, valueColor = HarmonicColors.Amber, divider = divider)
}
