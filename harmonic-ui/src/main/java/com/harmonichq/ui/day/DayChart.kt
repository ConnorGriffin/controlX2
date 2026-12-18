package com.harmonichq.ui.day

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.VectorPainter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import com.harmonichq.ui.now.banded
import com.harmonichq.ui.now.smooth
import com.harmonichq.ui.theme.HarmonicColors
import com.harmonichq.ui.theme.HarmonicIcons
import com.harmonichq.ui.theme.Inter
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max

/** Readings further apart than this, in minutes, break the line: a sensor gap. */
private const val GAP_MIN = 10
/** U/h: the least each side of the basal scale reaches, and the room above the largest bar. */
private const val BASAL_FLOOR = 0.3
private const val BASAL_HEADROOM = 1.15

/**
 * One day, midnight to midnight, as `mockups/now/d1-day.png` draws it: sleep washed faintly
 * behind with its moon, the dotted 70 and 180 lines, the glucose line broken at sensor gaps over
 * its fill, a Pattern glyph over each moment the engine counted, the day's boluses and logged
 * carbs beneath the line, and basal as its difference from the pump profile's dashed line, a
 * suspend hatched down by the whole programmed rate. No scale numbers on basal. Today's line
 * stops at its last reading and the rest stays empty.
 */
@Composable
internal fun DayChart(day: DayAnswer, range: TargetRange, modifier: Modifier = Modifier) {
    val text = rememberTextMeasurer()
    val label = TextStyle(fontFamily = Inter, fontSize = 12.sp, color = HarmonicColors.Meta, fontFeatureSettings = "tnum")
    val moon = rememberVectorPainter(DayIcons.Moon)
    val icons = mapOf(
        Mark.Meal to rememberVectorPainter(HarmonicIcons.Drop),
        Mark.Correction to rememberVectorPainter(DayIcons.Correction),
        Mark.Carbs to rememberVectorPainter(HarmonicIcons.Carbs),
        Mark.Pattern to rememberVectorPainter(DayIcons.Pattern),
    )
    val start = day.date.atStartOfDay()
    val events = day.events()
    Canvas(modifier.semantics { contentDescription = "Glucose, insulin and carbs, ${DayText.date(day.date)}" }) {
        val dp = density
        val x1 = size.width - 34 * dp
        val y0 = 8 * dp
        val y1 = size.height - 102 * dp
        val base = y1 + 54 * dp
        fun x(t: LocalDateTime) = x1 * ChronoUnit.SECONDS.between(start, t).coerceIn(0, 86_400) / 86_400f

        val cgm = day.timeline.cgm
        val lo = minOf(50.0, floor(((cgm.minOfOrNull { it.bg } ?: 50.0) - 10) / 10) * 10).toFloat()
        val hi = maxOf(220.0, ceil(((cgm.maxOfOrNull { it.bg } ?: 220.0) + 10) / 10) * 10).toFloat()
        fun y(g: Number) = y1 - (g.toFloat() - lo) / (hi - lo) * (y1 - y0)

        // Sleep, behind everything.
        for (w in day.timeline.sleepWindows) {
            val a = x(w.start)
            val b = x(w.end)
            if (b <= a) continue
            drawRoundRect(Color.White.copy(alpha = 0.035f), Offset(a, 0f), Size(b - a, y1 + 76 * dp), CornerRadius(8 * dp))
            if (b - a >= 27 * dp) icon(moon, HarmonicColors.Meta, Offset(a + 6 * dp, 6 * dp), 15 * dp)
        }

        // The target range's two edges and their numbers.
        for (g in listOf(range.high, range.low)) {
            drawLine(
                DayColors.Target, Offset(0f, y(g)), Offset(x1 + 6 * dp, y(g)), strokeWidth = 1.5f * dp,
                cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.01f, 6 * dp)),
            )
            val m = text.measure(g.toString(), label)
            drawText(m, topLeft = Offset(size.width - m.size.width, y(g) + 4 * dp - m.firstBaseline))
        }

        // The line, broken at sensor gaps, over its fill.
        val runs = mutableListOf<MutableList<Offset>>()
        var last: Cgm? = null
        for (r in cgm) {
            if (last == null || ChronoUnit.MINUTES.between(last.t, r.t) > GAP_MIN) runs.add(mutableListOf())
            runs.last().add(Offset(x(r.t), y(r.bg)))
            last = r
        }
        for (run in runs) {
            val path = smooth(run)
            val top = run.minOf { it.y }
            val fill = Path().apply {
                addPath(path)
                lineTo(run.last().x, y1 + 4 * dp)
                lineTo(run.first().x, y1 + 4 * dp)
                close()
            }
            drawPath(fill, Brush.verticalGradient(listOf(DayColors.Fill.copy(alpha = 0.34f), DayColors.Fill.copy(alpha = 0f)), startY = top, endY = y1 + 4 * dp))
            if (run.size == 1) drawCircle(HarmonicColors.InRangeLine, 1.5f * dp, run[0]) else banded(path, y(range.high), y(range.low), 3 * dp)
        }

        // A Pattern glyph over each moment the engine counted, then boluses and carbs in one row.
        val glyph = 16 * dp
        for (e in events) {
            val counted = e is DayEvent.Pattern || (e is DayEvent.Meal && e.habits.isNotEmpty()) || (e is DayEvent.Correction && e.habits.isNotEmpty())
            if (counted) icon(icons.getValue(Mark.Pattern), HarmonicColors.Ink, Offset(clampX(x(e.t), glyph, x1) - glyph / 2, y1 - 10 * dp), glyph)
        }
        var end = Float.NEGATIVE_INFINITY
        for (e in events) {
            val (mark, tint) = when (e) {
                is DayEvent.Meal -> Mark.Meal to HarmonicColors.Meal
                is DayEvent.Correction -> Mark.Correction to HarmonicColors.Ink
                is DayEvent.PreBolus -> Mark.Correction to HarmonicColors.Ink
                is DayEvent.Carbs -> Mark.Carbs to HarmonicColors.Meal
                else -> continue
            }
            // Marks close in time are nudged just clear of the one before.
            val at = clampX(max(x(e.t), end + glyph + 2 * dp), glyph, x1)
            end = at
            icon(icons.getValue(mark), tint, Offset(at - glyph / 2, y1 + 8 * dp), glyph)
        }

        basal(day.timeline.basal, ::x, base)
        drawLine(HarmonicColors.Meta, Offset(0f, base), Offset(x1, base), strokeWidth = 1 * dp, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3 * dp, 3 * dp)))
        val b = text.measure("Basal", label)
        drawText(b, topLeft = Offset(size.width - b.size.width, base + 4 * dp - b.firstBaseline))

        // The hours.
        for ((h, words) in listOf(0 to "12 AM", 6 to "6 AM", 12 to "12 PM", 18 to "6 PM", 24 to "12 AM")) {
            val m = text.measure(words, label)
            val at = x1 * h / 24f
            val left = if (h == 0) 0f else at - m.size.width / 2f
            drawText(m, topLeft = Offset(left, size.height - 8 * dp - m.firstBaseline))
        }
    }
}

private enum class Mark { Meal, Correction, Carbs, Pattern }

private fun clampX(x: Float, glyph: Float, right: Float) = x.coerceIn(glyph / 2, right - glyph / 2)

private fun DrawScope.icon(painter: VectorPainter, tint: Color, at: Offset, size: Float) =
    translate(at.x, at.y) { with(painter) { draw(Size(size, size), colorFilter = ColorFilter.tint(tint)) } }

/**
 * Basal as the website draws it: each held command's difference from the pump profile, a bar
 * above the dashed line where Control-IQ gave more and a lighter one below where it gave less.
 * A suspend reaches down by the whole programmed rate, hatched. A row with no programmed rate
 * (the pump's suspension sentinel) carries the last one served.
 */
private fun DrawScope.basal(rows: List<Basal>, x: (LocalDateTime) -> Float, base: Float) {
    val dp = density
    val reach = 22 * dp
    var carried: Double? = null
    class Bar(val from: Float, val to: Float, val diff: Double, val suspended: Boolean)
    val bars = rows.mapNotNull { r ->
        r.profileBasalRate?.let { carried = it }
        val minutes = r.durationMins ?: return@mapNotNull null
        val programmed = carried ?: return@mapNotNull null
        val delivered = r.basalRate ?: 0.0
        val suspended = delivered == 0.0
        Bar(x(r.t), x(r.t.plusSeconds((minutes * 60).toLong())), if (suspended) -programmed else delivered - programmed, suspended)
    }
    val scale = max(BASAL_FLOOR, (bars.maxOfOrNull { abs(it.diff) } ?: 0.0) * BASAL_HEADROOM)
    for (bar in bars) {
        val w = (bar.to - bar.from - 1 * dp).coerceAtLeast(1 * dp)
        val h = (abs(bar.diff) / scale * reach).toFloat()
        if (h < 0.5f * dp) continue
        when {
            bar.suspended -> {
                val w2 = maxOf(w, 6 * dp)
                clipRect(bar.from, base, bar.from + w2, base + h) {
                    drawRect(HarmonicColors.Canvas, Offset(bar.from, base), Size(w2, h))
                    var s = -h
                    while (s < w2) {
                        drawLine(HarmonicColors.Ink, Offset(bar.from + s, base + h), Offset(bar.from + s + h, base), strokeWidth = 1.3f * dp)
                        s += 4 * dp
                    }
                }
                drawRect(HarmonicColors.Ink, Offset(bar.from, base), Size(w2, h), style = Stroke(1 * dp))
            }
            bar.diff > 0 -> drawRoundRect(HarmonicColors.Meta, Offset(bar.from, base - h), Size(w, h), CornerRadius(1 * dp))
            else -> drawRoundRect(DayColors.BasalLow, Offset(bar.from, base), Size(w, h), CornerRadius(1 * dp))
        }
    }
}
