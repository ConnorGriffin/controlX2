package com.harmonichq.ui.insights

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.harmonichq.ui.components.ButtonKind
import com.harmonichq.ui.components.HarmonicButton
import com.harmonichq.ui.components.TopBar
import com.harmonichq.ui.theme.HarmonicColors
import com.harmonichq.ui.theme.HarmonicIcons
import com.harmonichq.ui.theme.HarmonicType

/** A change for the better, and for the worse. */
private val Better = Color(0xFF7FB78A)
private val Worse = Color(0xFFE07A70)

private val Down = HarmonicIcons.line("M6 9l6 6 6-6", width = 2f)

/**
 * Insights: the change being watched as a card at the top (gone when nothing is watched), then
 * the engine's suggestions in its order, the first open. Tapping a row opens it in its place and
 * closes the one open; the open card's chevron closes it. Tapping the watched card calls
 * [onWatched]. Done on a setting suggestion tells [link] it was programmed into the pump.
 *
 * It reads [link]'s last answers and asks for new ones each time it comes to the front; the last
 * answers stay on screen until new ones land.
 */
@Composable
fun InsightsPage(link: InsightsLink, onSettings: () -> Unit, onWatched: () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(link, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { link.refresh() }
    }
    val model = link.answers?.let(InsightsModel::of)
    // The subject open, the first when he has opened nothing, or none once he closed it.
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    var closed by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        TopBar("Insights", onSettings)
        if (model == null) return@Column
        val shown = model.suggestions.map { it.subject }
        val open = when {
            closed -> null
            opened in shown -> opened
            else -> shown.firstOrNull()
        }
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
            model.watched?.let { w ->
                item(key = "watched") { WatchedCard(w, onWatched, Modifier.padding(top = 4.dp, bottom = 12.dp)) }
            }
            items(model.suggestions, key = { it.subject }) { s ->
                if (s.subject == open) {
                    val close = { closed = true }
                    when (s) {
                        is PatternSuggestion -> PatternCard(s, close)
                        is SettingSuggestion -> SettingCard(s, close, onDone = { link.done(s.subject) })
                    }
                } else {
                    SuggestionRow(s) { opened = s.subject; closed = false }
                }
            }
        }
    }
}

// --- Pieces -------------------------------------------------------------------

/** "Basal" in ink, then its block in meta: a setting's name as every Insights title prints it. */
private fun named(title: String, startMin: Int?, endMin: Int?) = buildAnnotatedString {
    append(title)
    if (startMin != null && endMin != null) withStyle(SpanStyle(color = HarmonicColors.Meta, fontWeight = FontWeight.Normal)) { append(" ${block(startMin, endMin)}") }
}

/** "1.80 → 1.44 U/h": the old value and the arrow in meta, the new one in ink. */
@Composable
private fun Arrowed(before: Double, after: Double, decimals: Int, units: String, size: TextUnit, unitSize: TextUnit = 17.sp) {
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(color = HarmonicColors.Meta, fontWeight = FontWeight.Normal)) { append(format(before, decimals)) }
            withStyle(SpanStyle(color = HarmonicColors.Meta, fontWeight = FontWeight.Normal, fontSize = size * 0.65f)) { append("  →  ") }
            append(format(after, decimals))
            withStyle(SpanStyle(color = HarmonicColors.Meta, fontWeight = FontWeight.Normal, fontSize = unitSize)) { append(" $units") }
        },
        style = HarmonicType.Body.copy(fontSize = size, fontWeight = FontWeight.SemiBold),
    )
}

/** The chevron at a card's or row's right: down on a closed row, up on an open card. */
@Composable
private fun Chevron(up: Boolean, onClick: (() -> Unit)? = null) {
    val icon = @Composable {
        Icon(Down, contentDescription = if (up) "Close" else null, tint = HarmonicColors.Meta, modifier = Modifier.size(18.dp).rotate(if (up) 180f else 0f))
    }
    if (onClick != null) IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) { icon() } else icon()
}

/** Day n of N with its bar, amber while the change is watched. */
@Composable
private fun Days(w: WatchedChange, size: TextUnit) =
    Text("Day ${w.daysElapsed} of ${w.daysRequired}", style = HarmonicType.Body.copy(fontSize = size, fontWeight = FontWeight.Medium, color = HarmonicColors.Amber))

@Composable
private fun Progress(w: WatchedChange, modifier: Modifier = Modifier) {
    val done = if (w.daysRequired > 0) (w.daysElapsed.toFloat() / w.daysRequired).coerceIn(0f, 1f) else 1f
    Box(modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(HarmonicColors.Rule)) {
        Box(Modifier.fillMaxWidth(done).height(4.dp).clip(RoundedCornerShape(2.dp)).background(HarmonicColors.Amber))
    }
}

/** The surface card every open item and the watched change sit in. */
@Composable
private fun Card(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(HarmonicColors.Surface)) { content() }
}

/** ▲ or ▼ with the amount, green the better way and red the worse; plain when it did not move. */
@Composable
private fun ChangeText(c: Change, size: TextUnit, weight: FontWeight = FontWeight.Medium) {
    val color = when (c.favorable) { true -> Better; false -> Worse; null -> HarmonicColors.Meta }
    val arrow = when (c.up) { true -> "▲ "; false -> "▼ "; null -> "" }
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(fontSize = size * 0.6f)) { append(arrow) }
            append(format(c.amount, c.decimals))
        },
        style = HarmonicType.Body.copy(fontSize = size, fontWeight = weight, color = color),
    )
}

// --- The list -----------------------------------------------------------------

@Composable
private fun WatchedCard(w: WatchedChange, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Card(modifier.clickable(onClick = onClick).semantics { contentDescription = "Watched change" }) {
        Column(Modifier.padding(start = 16.dp, end = 14.dp, top = 13.dp, bottom = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(named(w.title, w.startMin, w.endMin), style = HarmonicType.Body.copy(fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f))
                Days(w, 13.sp)
                Spacer(Modifier.width(8.dp))
                Icon(HarmonicIcons.Next, contentDescription = null, tint = HarmonicColors.Meta, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.height(4.dp))
            Arrowed(w.before, w.after, w.decimals, w.units, 22.sp, 15.sp)
            Progress(w, Modifier.padding(top = 10.dp))
        }
    }
}

/** A closed suggestion: its title and count, its level against Typical, and the chevron. */
@Composable
private fun SuggestionRow(s: Suggestion, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick)) {
        Row(Modifier.fillMaxWidth().height(60.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                when (s) {
                    is PatternSuggestion -> {
                        Text(s.title, style = HarmonicType.Body.copy(fontWeight = FontWeight.Medium), maxLines = 1)
                        s.count?.let { Text("${it.count} of ${it.denominator} ${it.noun}", style = HarmonicType.Label.copy(fontSize = 13.sp), modifier = Modifier.padding(top = 2.dp)) }
                    }
                    is SettingSuggestion -> {
                        Text(named(s.title, s.startMin, s.endMin), style = HarmonicType.Body.copy(fontWeight = FontWeight.Medium), maxLines = 1)
                        Text("${format(s.current, s.decimals)} → ${format(s.suggested, s.decimals)} ${s.units}", style = HarmonicType.Label.copy(fontSize = 13.sp), modifier = Modifier.padding(top = 2.dp))
                    }
                }
            }
            if (s is PatternSuggestion) s.impact?.let { i ->
                Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(end = 8.dp)) {
                    Text(i.label, style = HarmonicType.Label.copy(fontSize = 13.sp))
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(format(i.own, 0), style = HarmonicType.Body.copy(fontWeight = FontWeight.SemiBold))
                        ChangeText(i.change, 15.sp)
                    }
                }
            }
            Chevron(up = false)
        }
        HorizontalDivider(thickness = 1.dp, color = HarmonicColors.Rule)
    }
}

@Composable
private fun Key(color: Color, name: String, count: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.width(14.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(color))
        Text(
            buildAnnotatedString {
                append(name)
                if (count != null) withStyle(SpanStyle(color = HarmonicColors.Meta)) { append(" $count") }
            },
            style = HarmonicType.Label.copy(fontSize = 13.sp, color = HarmonicColors.InkBody),
        )
    }
}

/** An open pattern: its count of its denominator, its level, and its chart against Typical. */
@Composable
private fun PatternCard(p: PatternSuggestion, onClose: () -> Unit) {
    Card(Modifier.padding(top = 4.dp, bottom = 4.dp)) {
        Column(Modifier.padding(start = 16.dp, end = 4.dp, top = 2.dp, bottom = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p.title, style = HarmonicType.PanelTitle, modifier = Modifier.weight(1f))
                Chevron(up = true, onClick = onClose)
            }
            Row(Modifier.padding(end = 12.dp), verticalAlignment = Alignment.Bottom) {
                p.count?.let {
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(fontSize = 28.sp, fontWeight = FontWeight.SemiBold, color = HarmonicColors.Ink)) { append("${it.count}") }
                            append(" of ${it.denominator} ${it.noun}")
                        },
                        style = HarmonicType.Secondary,
                    )
                }
                Spacer(Modifier.weight(1f))
                p.impact?.let { i ->
                    Text(
                        buildAnnotatedString {
                            append("${i.label} ")
                            withStyle(SpanStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = HarmonicColors.Ink)) { append(format(i.own, 0)) }
                        },
                        style = HarmonicType.Secondary,
                    )
                }
            }
            p.traces?.let {
                PatternChart(it, p.tone, Modifier.padding(top = 10.dp, end = 12.dp).fillMaxWidth().height(150.dp).semantics { contentDescription = "${p.title}, against Typical" })
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Key(lineOf(p.tone), "Pattern")
                    Key(TypicalLine, "Typical")
                }
            }
        }
    }
}

@Composable
private fun Cell(name: String, value: String) {
    Column {
        Text(name, style = HarmonicType.Label)
        Text(value, style = HarmonicType.Body.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.padding(top = 2.dp))
    }
}

/** An open setting suggestion: programmed → suggested, the evidence, and Done. */
@Composable
private fun SettingCard(s: SettingSuggestion, onClose: () -> Unit, onDone: () -> Unit) {
    Card(Modifier.padding(top = 4.dp, bottom = 4.dp)) {
        Column(Modifier.padding(start = 16.dp, end = 4.dp, top = 2.dp, bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(named(s.title, s.startMin, s.endMin), style = HarmonicType.PanelTitle, modifier = Modifier.weight(1f))
                Chevron(up = true, onClick = onClose)
            }
            Column(Modifier.padding(end = 12.dp)) {
                Arrowed(s.current, s.suggested, s.decimals, s.units, 34.sp)
                EstimatePlot(s, Modifier.padding(top = 14.dp).fillMaxWidth().height(92.dp).semantics { contentDescription = "${s.countLabel}, against the estimate" })
                Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Cell("Estimate", format(s.estimate.value, s.decimals))
                    Cell("Range", "${format(s.estimate.lo, s.decimals)} to ${format(s.estimate.hi, s.decimals)}")
                    Cell(s.countLabel, "${s.count}")
                }
                HarmonicButton("Done", onDone, Modifier.fillMaxWidth())
            }
        }
    }
}

// --- The watched change -------------------------------------------------------

/**
 * The change being watched: its setting and block, old → new, Day n of N, the block's glucose
 * before and after, and In range, Below 70, Above 180 and Mean. End Trial shows once the engine
 * accepts it and calls [onEnd]. With nothing watched it shows its Back alone.
 */
@Composable
fun WatchedChangePage(link: InsightsLink, onBack: () -> Unit, onEnd: (String) -> Unit) {
    val w = link.answers?.let(InsightsModel::of)?.watched
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().height(56.dp).padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(HarmonicIcons.Back, contentDescription = "Back", tint = HarmonicColors.Ink)
            }
            if (w != null) Text(named(w.title, w.startMin, w.endMin), style = HarmonicType.Title)
        }
        if (w == null) return@Column
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.Bottom) {
                    Box(Modifier.weight(1f)) { Arrowed(w.before, w.after, w.decimals, w.units, 28.sp) }
                    Days(w, 15.sp)
                }
                Progress(w, Modifier.padding(top = 12.dp))
            }
            w.comparison?.let { c ->
                if (w.startMin != null && w.endMin != null) item {
                    Card(Modifier.padding(top = 16.dp)) {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                            Text("Glucose", style = HarmonicType.Body.copy(fontWeight = FontWeight.Medium), modifier = Modifier.padding(bottom = 8.dp))
                            val minutes = ((w.endMin - w.startMin) + 1440) % 1440
                            ChangeChart(c, w.startMin, if (minutes == 0) 1440 else minutes, Modifier.fillMaxWidth().height(158.dp).semantics { contentDescription = "Glucose, before and after" })
                            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                Key(BeforeLine, "Before", "${c.before.episodes} nights")
                                Key(HarmonicColors.Primary, "After", "${c.after.episodes} nights")
                            }
                        }
                    }
                }
            }
            if (w.rows.isNotEmpty()) item {
                Card(Modifier.padding(top = 12.dp)) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) {
                        w.rows.forEachIndexed { i, row ->
                            if (i > 0) HorizontalDivider(thickness = 1.dp, color = HarmonicColors.Rule)
                            MetricLine(row)
                        }
                    }
                }
            }
            if (w.canEnd) item {
                HarmonicButton("End Trial", { onEnd(w.trialId) }, Modifier.fillMaxWidth().padding(top = 12.dp), kind = ButtonKind.Secondary)
            }
        }
    }
}

@Composable
private fun MetricLine(row: MetricRow) {
    val meta = HarmonicType.Secondary
    Row(Modifier.fillMaxWidth().height(46.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(row.name, style = meta.copy(color = HarmonicColors.Ink), modifier = Modifier.weight(1f))
        Text(format(row.before, row.decimals), style = meta, modifier = Modifier.width(52.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
        Text("→", style = meta, modifier = Modifier.width(30.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Text(
            buildAnnotatedString {
                append(row.after?.let { format(it, row.decimals) } ?: "")
                if (row.unit == "%" && row.after != null) withStyle(SpanStyle(fontSize = 13.sp, fontWeight = FontWeight.Normal, color = HarmonicColors.Meta)) { append(" %") }
            },
            style = HarmonicType.Body.copy(fontWeight = FontWeight.SemiBold),
            modifier = Modifier.width(62.dp),
        )
        Box(Modifier.width(52.dp), contentAlignment = Alignment.CenterEnd) { row.change?.let { ChangeText(it, 15.sp) } }
    }
}
