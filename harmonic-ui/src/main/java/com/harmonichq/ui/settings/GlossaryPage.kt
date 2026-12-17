package com.harmonichq.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.harmonichq.ui.components.BackTopBar
import com.harmonichq.ui.components.HarmonicCard
import com.harmonichq.ui.theme.HarmonicColors
import com.harmonichq.ui.theme.HarmonicType

/**
 * The terms the app shows, each with its meaning in one line. Worded after Harmonic's own
 * glossary (`CONTEXT.md` in the harmonic repository) where it defines the term.
 */
internal val Terms = listOf(
    "Active profile" to "The pump's schedule of basal, carb ratio and correction factor by time of day.",
    "Basal" to "Background insulin the pump gives through the day, in units per hour.",
    "Carb ratio" to "Grams of carb covered by one unit of insulin.",
    "Control-IQ" to "Tandem's automated insulin delivery, which adjusts the programmed basal in real time.",
    "Correction factor" to "How far one unit of insulin drops glucose, in mg/dL.",
    "Insulin left" to "Units left in the cartridge, as the pump reports them.",
    "Pairing code" to "The code the pump shows to connect a phone: 6 digits or 16 characters.",
    "Sensor" to "The CGM sensor, and the time left in its session.",
    "Site and cartridge" to "How long since the cartridge was last filled.",
    "Tandem Source" to "Tandem's online platform that holds pump and CGM history.",
)

/** Glossary, opened from Settings, with Back. */
@Composable
fun GlossaryPage(onBack: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        BackTopBar("Glossary", onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 20.dp)) {
            HarmonicCard {
                Terms.forEachIndexed { i, (term, meaning) ->
                    if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), thickness = 1.dp, color = HarmonicColors.Rule)
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Text(term, style = HarmonicType.Body)
                        Text(meaning, style = HarmonicType.Secondary, modifier = Modifier.padding(top = 2.dp))
                    }
                }
            }
        }
    }
}
