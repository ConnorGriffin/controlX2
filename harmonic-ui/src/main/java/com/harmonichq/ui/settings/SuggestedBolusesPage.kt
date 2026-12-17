package com.harmonichq.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.harmonichq.ui.components.BackTopBar
import com.harmonichq.ui.components.CardSwitchRow
import com.harmonichq.ui.components.HarmonicCard
import com.harmonichq.ui.theme.HarmonicColors
import com.harmonichq.ui.theme.HarmonicType
import java.math.BigDecimal

/**
 * Suggested boluses as Settings sees them: whether oref0 suggests ([on], off until he turns it on),
 * the most insulin on board it may suggest up to ([maxOnBoardHundredths], oref0's max_iob) and the
 * largest one suggestion may be, in minutes of basal ([largestMinutes]).
 */
data class SuggestionSettings(val on: Boolean = false, val maxOnBoardHundredths: Int = 1_000, val largestMinutes: Int = 30)

/** Settings' link to suggested boluses. [settings] is read during composition: back it with Compose state. */
interface SuggestionsLink {
    val settings: SuggestionSettings
    fun turn(on: Boolean)
}

/**
 * Settings → Suggested boluses: Suggestions, a switch; then Max on board and Largest, dimmed
 * while Suggestions is off. No setting here delivers without a tap.
 */
@Composable
fun SuggestedBolusesPage(link: SuggestionsLink, onBack: () -> Unit) {
    val s = link.settings
    Column(Modifier.fillMaxSize()) {
        BackTopBar("Suggested boluses", onBack)
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            HarmonicCard { CardSwitchRow("Suggestions", s.on, link::turn) }
            HarmonicCard(Modifier.alpha(if (s.on) 1f else 0.45f)) {
                Value("Max on board", BigDecimal(s.maxOnBoardHundredths).movePointLeft(2).setScale(2).toPlainString(), "U")
                HorizontalDivider(Modifier.padding(start = 16.dp, end = 14.dp), thickness = 1.dp, color = HarmonicColors.Rule)
                Value("Largest", s.largestMinutes.toString(), "min of basal")
            }
        }
    }
}

/** A row that shows a setting: its name, and its value with the unit after it. */
@Composable
private fun Value(name: String, value: String, unit: String) {
    Row(Modifier.fillMaxWidth().height(60.dp).padding(start = 16.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, style = HarmonicType.Body, modifier = Modifier.weight(1f))
        Text(
            buildAnnotatedString {
                append(value)
                withStyle(SpanStyle(fontSize = 15.sp, fontWeight = FontWeight.Normal, color = HarmonicColors.Meta)) { append(" $unit") }
            },
            style = HarmonicType.Body.copy(fontWeight = FontWeight.SemiBold),
        )
    }
}
