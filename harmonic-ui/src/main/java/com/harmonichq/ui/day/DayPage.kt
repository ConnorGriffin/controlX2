package com.harmonichq.ui.day

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.harmonichq.ui.components.HarmonicCard
import com.harmonichq.ui.components.TopBar
import com.harmonichq.ui.components.Working
import com.harmonichq.ui.components.UpdatingMark
import com.harmonichq.ui.theme.HarmonicColors
import com.harmonichq.ui.theme.HarmonicIcons
import com.harmonichq.ui.theme.HarmonicType
import java.time.LocalDate

/**
 * What Day holds on screen besides the engine's answers: the day he picked, whether the date
 * picker is open, and the Lows or Rises he is answering. One per shell, so the picker and the
 * panel can cover the tab bar.
 */
@Stable
class DayScreen {
    /** The day he picked; null opens the latest day with readings. */
    var picked by mutableStateOf<LocalDate?>(null)
    /** The day on screen: the one he picked once it is answered, until then the one before. */
    var shown by mutableStateOf<LocalDate?>(null)
        internal set
    var picking by mutableStateOf(false)
    internal var asking by mutableStateOf<Asking?>(null)

    /** Opens the Lows ("low") or Rises ("missed-meal") panel on the first unanswered one. */
    internal fun ask(detector: String, prompts: List<Prompt>) {
        val open = prompts.open(detector)
        if (open.isNotEmpty()) asking = Asking(detector, open)
    }
}

/**
 * The questions of one kind as they stood when the panel opened, so "1 of 2" counts through the
 * same list while his answers take each one away.
 */
@Stable
internal class Asking(val detector: String, val prompts: List<Prompt>) {
    var index by mutableIntStateOf(0)
    var yes by mutableStateOf(false)
    var grams by mutableStateOf("")
    val prompt: Prompt get() = prompts[index]
}

/**
 * Day: one day's glucose, insulin and carbs, and the Lows and Rises still to answer
 * (`mockups/now/d1-day.png`, right). The title opens the date picker; the chart's corner button
 * opens it full screen with [onChart]. It keeps the day it shows on screen while the next one is
 * answered. Before any answer it shows [Working] while the engine works, and is the bare tab
 * otherwise; over older answers the title bar shows [UpdatingMark] ([DayLink.updating]).
 */
@Composable
fun DayPage(link: DayLink, screen: DayScreen, onSettings: () -> Unit, onChart: () -> Unit) {
    val state = link.state
    val wanted = screen.picked ?: state.latest
    LaunchedEffect(wanted) { wanted?.let(link::open) }
    val onScreen = wanted?.takeIf { it in state.days } ?: screen.shown?.takeIf { it in state.days }
    SideEffect { screen.shown = onScreen }
    val day = onScreen?.let(state.days::get)
    if (day == null) {
        Column(Modifier.fillMaxSize()) {
            TopBar("Day", onSettings)
            if (link.updating) Working()
        }
        return
    }
    Column(Modifier.fillMaxSize()) {
        DateBar(day.date, open = screen.picking, onDate = { screen.picking = !screen.picking }, onSettings = onSettings, updating = link.updating)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Box(Modifier.padding(top = 4.dp)) {
                DayChart(day, state.targetRange, Modifier.fillMaxWidth().height(262.dp))
                IconButton(onClick = onChart, modifier = Modifier.align(Alignment.TopEnd).offset(x = 14.dp, y = (-16).dp).size(48.dp)) {
                    Icon(DayIcons.Grow, contentDescription = "Open the chart", tint = HarmonicColors.Meta, modifier = Modifier.size(18.dp))
                }
            }
            Questions(state.prompts, onOpen = { screen.ask(it, state.prompts) })
            day.timeline.insulinTotals?.let { InsulinCard(it) }
            Spacer(Modifier.height(8.dp))
            day.events().forEach { EventRow(it) }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** The date as Day's title, with its chevron; Settings' gear on the right, or [trailing] in its place. */
@Composable
internal fun DateBar(
    date: LocalDate,
    open: Boolean?,
    onDate: () -> Unit = {},
    onSettings: () -> Unit = {},
    trailing: (@Composable () -> Unit)? = null,
    updating: Boolean = false,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(56.dp)
            .padding(start = 20.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val title = DayText.date(date)
        Row(
            Modifier
                .weight(1f)
                .height(48.dp)
                .then(if (open != null) Modifier.clickable(role = Role.Button, onClickLabel = if (open) "Close the dates" else "Pick a date", onClick = onDate) else Modifier),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(title, style = HarmonicType.Title)
            if (open != null) Icon(if (open) DayIcons.Up else DayIcons.Down, contentDescription = null, tint = HarmonicColors.Primary, modifier = Modifier.size(20.dp))
        }
        if (trailing != null) {
            trailing()
        } else {
            if (updating) UpdatingMark()
            IconButton(onClick = onSettings, modifier = Modifier.size(48.dp)) {
                Icon(HarmonicIcons.Settings, contentDescription = "Settings", tint = HarmonicColors.Meta)
            }
        }
    }
}

/** Lows and Rises still to answer, each a row with its count; none when every one is answered. */
@Composable
private fun Questions(prompts: List<Prompt>, onOpen: (String) -> Unit) {
    val rows = listOf(Prompt.LOW to "Lows", Prompt.RISE to "Rises").map { (d, name) -> Triple(d, name, prompts.open(d).size) }.filter { it.third > 0 }
    if (rows.isEmpty()) return
    HarmonicCard(Modifier.padding(top = 10.dp)) {
        rows.forEachIndexed { i, (detector, name, count) ->
            if (i > 0) HorizontalDivider(Modifier.padding(start = 16.dp, end = 14.dp), thickness = 1.dp, color = HarmonicColors.Rule)
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { onOpen(detector) }
                    .height(52.dp)
                    .padding(start = 16.dp, end = 14.dp)
                    .semantics(mergeDescendants = true) { contentDescription = "$name, $count" },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Triangle(down = detector == Prompt.LOW)
                Text(name, style = HarmonicType.Body.copy(fontWeight = FontWeight.Medium), modifier = Modifier.padding(start = 10.dp).weight(1f))
                Text(count.toString(), style = HarmonicType.Body.copy(color = HarmonicColors.Meta))
                Icon(HarmonicIcons.Next, contentDescription = null, tint = HarmonicColors.Meta, modifier = Modifier.padding(start = 8.dp).size(18.dp))
            }
        }
    }
}

/** ▼ red for Lows, ▲ yellow for Rises. */
@Composable
private fun Triangle(down: Boolean) {
    Canvas(Modifier.size(width = 12.dp, height = 11.dp)) {
        val p = Path().apply {
            if (down) {
                moveTo(0f, 0f); lineTo(size.width, 0f); lineTo(size.width / 2, size.height)
            } else {
                moveTo(0f, size.height); lineTo(size.width, size.height); lineTo(size.width / 2, 0f)
            }
            close()
        }
        drawPath(p, if (down) HarmonicColors.GlucoseLow else HarmonicColors.GlucoseHigh)
    }
}

/** The day's insulin: the total, a bar of its parts, and each part's units. Suggested only on a day with one. */
@Composable
private fun InsulinCard(t: InsulinTotals) {
    val parts = listOfNotNull(
        Part("Basal", t.basal, DayColors.BasalLow),
        Part("Meal", t.meal, HarmonicColors.Meal),
        Part("Correction", t.correction, DayColors.Correction),
        Part("Suggested", t.suggested, HarmonicColors.Primary).takeIf { t.suggested > 0 },
        Part("Control-IQ", t.controlIqBolus, null),
    )
    HarmonicCard(Modifier.padding(top = 12.dp)) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Text("Insulin", style = HarmonicType.Secondary, modifier = Modifier.weight(1f).padding(bottom = 3.dp))
                Text(units(DayText.fixed(t.total, 2), 22), style = HarmonicType.Body.copy(fontSize = 22.sp, fontWeight = FontWeight.SemiBold))
            }
            Row(Modifier.padding(top = 10.dp, bottom = 12.dp).fillMaxWidth().height(12.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                parts.filter { it.units > 0 }.forEach { p ->
                    Box(Modifier.weight(p.units.toFloat()).height(12.dp).clip(RoundedCornerShape(3.dp)).then(if (p.color != null) Modifier.background(p.color) else Modifier)) {
                        if (p.color == null) Hatch()
                    }
                }
            }
            if (parts.size <= 4) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { parts.forEach { PartKey(it) } }
            } else {
                // Five parts do not fit one row at 360 dp: rows of three, in columns.
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    parts.chunked(3).forEach { row ->
                        Row(Modifier.fillMaxWidth()) {
                            row.forEach { PartKey(it, Modifier.weight(1f)) }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PartKey(p: Part, modifier: Modifier = Modifier) {
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(Modifier.size(8.dp).clip(RoundedCornerShape(2.dp)).then(if (p.color != null) Modifier.background(p.color) else Modifier)) {
                if (p.color == null) Hatch()
            }
            Text(p.name, style = HarmonicType.Label)
        }
        Text(DayText.fixed(p.units, 2), style = HarmonicType.Body.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.padding(top = 2.dp))
    }
}

private class Part(val name: String, val units: Double, val color: Color?)

/** Control-IQ's stripes: light and dark, slanting up to the right. */
@Composable
private fun Hatch() {
    Canvas(Modifier.fillMaxSize()) {
        drawRect(HarmonicColors.Rule)
        val step = 5 * density
        var x = -size.height
        while (x < size.width + size.height) {
            drawLine(DayColors.Correction, Offset(x, size.height), Offset(x + size.height, 0f), strokeWidth = 2 * density)
            x += step
        }
    }
}

/** One row of the day's list: the time, the glyph, what it was, the grams and the units. */
@Composable
internal fun EventRow(e: DayEvent) {
    val (icon, tint) = glyph(e)
    val grams = when (e) {
        is DayEvent.Meal -> e.carbs
        is DayEvent.Carbs -> e.grams
        else -> null
    }
    val insulin = when (e) {
        is DayEvent.Meal -> e.insulin
        is DayEvent.Correction -> e.insulin
        is DayEvent.PreBolus -> e.insulin
        else -> null
    }
    Column {
        Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(DayText.time(e.t), style = HarmonicType.Secondary, modifier = Modifier.width(80.dp), maxLines = 1)
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
            Text(e.name, style = HarmonicType.Body.copy(fontSize = 15.sp), modifier = Modifier.padding(start = 10.dp).weight(1f), maxLines = 1)
            if (grams != null) Text("${DayText.whole(grams)} g", style = HarmonicType.Secondary, modifier = Modifier.padding(end = 16.dp))
            if (e is DayEvent.PreBolus && e.minutes != null) Text("${e.minutes} min", style = HarmonicType.Secondary, modifier = Modifier.padding(end = 16.dp))
            if (insulin != null) Text(units(DayText.fixed(insulin, 2), 15), style = HarmonicType.Body.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold))
        }
        HorizontalDivider(thickness = 1.dp, color = HarmonicColors.Rule)
    }
}

internal fun glyph(e: DayEvent): Pair<ImageVector, Color> = when (e) {
    is DayEvent.Meal -> HarmonicIcons.Drop to HarmonicColors.Meal
    is DayEvent.Correction -> DayIcons.Correction to if (e.suggested) HarmonicColors.Primary else HarmonicColors.Ink
    is DayEvent.PreBolus -> DayIcons.Clock to HarmonicColors.Primary
    is DayEvent.Carbs -> HarmonicIcons.Carbs to HarmonicColors.Meal
    is DayEvent.Site -> DayIcons.Site to HarmonicColors.Ink
    is DayEvent.Pattern -> DayIcons.Pattern to HarmonicColors.Ink
}

/** "1.86 U", the unit in plain grey. */
private fun units(number: String, size: Int) = buildAnnotatedString {
    append(number)
    withStyle(SpanStyle(fontWeight = FontWeight.Normal, color = HarmonicColors.Meta, fontSize = if (size >= 22) 15.sp else size.sp)) { append(" U") }
}
