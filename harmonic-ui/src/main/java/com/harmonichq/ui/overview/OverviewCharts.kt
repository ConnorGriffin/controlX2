package com.harmonichq.ui.overview

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.harmonichq.ui.now.smooth
import com.harmonichq.ui.theme.HarmonicColors
import com.harmonichq.ui.theme.Inter
import kotlin.math.ceil
import kotlin.math.floor

private val Label = TextStyle(fontFamily = Inter, fontSize = 12.sp, color = HarmonicColors.Meta, fontFeatureSettings = "tnum")
private val RowLabel = Label.copy(fontSize = 13.sp, color = HarmonicColors.Ink)
private val Target = HarmonicColors.GlucoseInRange.copy(alpha = 0.6f)
private val Blue = HarmonicColors.Primary

/** The meal sizes' colours, lightest for the smallest, as the pictures draw them. */
private val SizeColors = listOf(Color(0xFFC3D6EE), Color(0xFFA9C5EC), Color(0xFF91B6E9), Blue)

private val Clock = listOf("12 AM", "6 AM", "12 PM", "6 PM", "12 AM")

/** Text right-aligned to the chart's edge, centred on [y]'s baseline as the pictures place it. */
private fun DrawScope.rightLabel(text: TextMeasurer, s: String, y: Float) {
    val m = text.measure(s, Label)
    drawText(m, topLeft = Offset(size.width - m.size.width, y + 4 * density - m.firstBaseline))
}

/** The day's times along the bottom: the first from the left edge, the rest centred on their place. */
private fun DrawScope.clock(text: TextMeasurer, x1: Float, baseline: Float) {
    Clock.forEachIndexed { i, s ->
        val m = text.measure(s, Label)
        val x = x1 * i / (Clock.size - 1)
        drawText(m, topLeft = Offset(if (i == 0) 0f else x - m.size.width / 2f, baseline - m.firstBaseline))
    }
}

/**
 * The glucose profile: each supported bin's 10th to 90th percentiles, then 25th to 75th, filled in
 * the colour of the range they fall in, and the median as a line. A run of unsupported bins breaks
 * the line and the bands. The target lines at 70 and 180, the times along the bottom; no key.
 */
@Composable
internal fun GlucoseProfileChart(t: TimeOfDay, modifier: Modifier) {
    val text = rememberTextMeasurer()
    Canvas(modifier.semantics { contentDescription = "Glucose profile" }) {
        val dp = density
        val x1 = size.width - 28 * dp
        val y0 = 8 * dp
        val y1 = size.height - 30 * dp
        val pooled = t.pooled
        val shown = pooled?.bins.orEmpty().filter { it.supported }
        val lo = minOf(50.0, (shown.minOfOrNull { it.p10 } ?: 50.0) - 5).toFloat()
        val hi = maxOf(260.0, (shown.maxOfOrNull { it.p90 } ?: 260.0) + 5).toFloat()
        fun y(g: Number) = y1 - (g.toFloat() - lo) / (hi - lo) * (y1 - y0)

        if (pooled != null) {
            fun x(minute: Int) = x1 * (minute + pooled.binMinutes / 2f) / 1440f
            val high = y(t.targetHigh)
            val low = y(t.targetLow)
            for (run in runs(pooled.bins)) {
                if (run.size < 2) continue
                fun band(top: (ProfileBin) -> Double, bottom: (ProfileBin) -> Double) =
                    smooth(run.reversed().map { Offset(x(it.minute), y(bottom(it))) }, smooth(run.map { Offset(x(it.minute), y(top(it))) }), join = true).apply { close() }
                ranged(band({ it.p90 }, { it.p10 }), high, low, 0.25f)
                ranged(band({ it.p75 }, { it.p25 }), high, low, 0.4f)
            }
            for (run in runs(pooled.bins)) {
                if (run.size < 2) continue
                drawPath(smooth(run.map { Offset(x(it.minute), y(it.median)) }), HarmonicColors.Ink, style = Stroke(3 * dp, cap = StrokeCap.Round))
            }
        }
        for (g in listOf(t.targetHigh, t.targetLow)) {
            drawLine(
                Target, Offset(0f, y(g)), Offset(x1 + 4 * dp, y(g)), strokeWidth = 1.5f * dp,
                cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.01f, 6 * dp)),
            )
            rightLabel(text, g.toString(), y(g))
        }
        clock(text, x1, size.height - 6 * dp)
    }
}

/** Runs of supported bins, in the day's order. */
private fun runs(bins: List<ProfileBin>): List<List<ProfileBin>> {
    val out = mutableListOf<MutableList<ProfileBin>>()
    var open = false
    for (b in bins) {
        if (!b.supported) { open = false; continue }
        if (!open) { out.add(mutableListOf()); open = true }
        out.last().add(b)
    }
    return out
}

/** Fills [path] yellow above [high], green between, red under [low]. */
private fun DrawScope.ranged(path: Path, high: Float, low: Float, alpha: Float) {
    clipRect(top = 0f, bottom = high) { drawPath(path, HarmonicColors.GlucoseHigh, alpha = alpha) }
    clipRect(top = high, bottom = low) { drawPath(path, HarmonicColors.GlucoseInRange, alpha = alpha) }
    clipRect(top = low, bottom = size.height) { drawPath(path, HarmonicColors.GlucoseLow, alpha = alpha) }
}

/**
 * The basal estimate across the day's 48 slots: the programmed rate a dashed step (Current), each
 * slot's estimate a tick (Estimate) over its range (Range), and ▲ or ▼ above a slot the engine
 * stages a raise or a lower for. Scale lines every 0.5 U/h.
 */
@Composable
internal fun BasalChart(slots: List<BasalSlot>, modifier: Modifier) {
    val text = rememberTextMeasurer()
    Canvas(modifier.semantics { contentDescription = "Basal estimate" }) {
        val dp = density
        val x1 = size.width - 30 * dp
        val y1 = size.height - 22 * dp
        val y0 = 6 * dp
        val values = slots.flatMap { listOfNotNull(it.current, it.estimate?.lo, it.estimate?.hi) }
        val first = floor((values.minOrNull() ?: 0.5) / 0.5) * 0.5
        val bottom = first - 0.1
        val top = bottom + ceil(((values.maxOrNull() ?: 1.5) + 0.1 - first) / 0.5) * 0.5
        fun y(v: Double) = (y1 - (v - bottom) / (top - bottom) * (y1 - y0)).toFloat()
        val step = x1 / 48
        fun x(slot: Int) = step * slot

        var tick = first
        while (tick < top) {
            drawLine(HarmonicColors.Rule, Offset(0f, y(tick)), Offset(x1, y(tick)), strokeWidth = 1 * dp)
            rightLabel(text, String.format(java.util.Locale.US, "%.1f", tick), y(tick))
            tick += 0.5
        }
        for (s in slots) {
            val e = s.estimate ?: continue
            drawRoundRect(
                Blue.copy(alpha = 0.24f), Offset(x(s.slot) + 0.6f * dp, y(e.hi)),
                Size(step - 1.2f * dp, y(e.lo) - y(e.hi)), CornerRadius(1 * dp),
            )
        }
        if (slots.isNotEmpty()) {
            val current = Path().apply {
                moveTo(0f, y(slots.first().current))
                for (s in slots) {
                    lineTo(x(s.slot), y(s.current))
                    lineTo(x(s.slot + 1), y(s.current))
                }
            }
            drawPath(current, HarmonicColors.Meta, style = Stroke(1.2f * dp, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3 * dp, 3 * dp))))
        }
        for (s in slots) {
            val e = s.estimate ?: continue
            drawLine(Blue, Offset(x(s.slot) + 0.5f * dp, y(e.value)), Offset(x(s.slot + 1) - 0.5f * dp, y(e.value)), strokeWidth = 2.2f * dp)
        }
        for (s in slots) {
            if (!s.assertsMove || (s.direction != "raise" && s.direction != "lower")) continue
            val base = minOf(y(s.estimate?.hi ?: s.current), y(s.current)) - 3 * dp
            triangle(Offset(x(s.slot) + step / 2 - 4 * dp, base - 7 * dp), Size(8 * dp, 7 * dp), s.direction == "raise", Blue)
        }
        clock(text, x1, size.height - 5 * dp)
    }
}

/**
 * Climb by meal size: for each size, the climbs' 10th to 90th percentiles a whisker, the 25th to
 * 75th a bar (Range) and the median a tick, against a scale every 50 mg/dL.
 */
@Composable
internal fun MealSizeChart(meals: MealSize, modifier: Modifier) {
    val text = rememberTextMeasurer()
    Canvas(modifier.semantics { contentDescription = "Climb by meal size" }) {
        val dp = density
        val left = 62 * dp
        val right = size.width - 8 * dp
        val climbs = meals.sizes.flatMap { listOfNotNull(it.climb.p10, it.climb.p90) }
        val from = minOf(-10.0, (climbs.minOrNull() ?: 0.0) - 5)
        val first = ceil(from / 50) * 50
        val last = maxOf(150.0, ceil((climbs.maxOrNull() ?: 150.0) / 50) * 50)
        val to = last + 5
        fun x(v: Double) = (left + (right - left) * (v - from) / (to - from)).toFloat()

        var tick = first
        while (tick <= last) {
            drawLine(HarmonicColors.Rule, Offset(x(tick), 0f), Offset(x(tick), 80 * dp), strokeWidth = 1 * dp)
            val m = text.measure(signed(tick), Label)
            drawText(m, topLeft = Offset(x(tick) - m.size.width / 2f, 94 * dp - m.firstBaseline))
            tick += 50
        }
        meals.sizes.forEachIndexed { i, row ->
            val y = (10 + 20 * i) * dp
            val m = text.measure(sizeName(row), RowLabel)
            drawText(m, topLeft = Offset(0f, y + 4 * dp - m.firstBaseline))
            val c = row.climb
            val color = SizeColors[i.coerceAtMost(SizeColors.size - 1)]
            if (c.p10 != null && c.p90 != null) {
                val w = 1.5f * dp
                drawLine(color, Offset(x(c.p10), y), Offset(x(c.p90), y), strokeWidth = w)
                drawLine(color, Offset(x(c.p10), y - 4 * dp), Offset(x(c.p10), y + 4 * dp), strokeWidth = w)
                drawLine(color, Offset(x(c.p90), y - 4 * dp), Offset(x(c.p90), y + 4 * dp), strokeWidth = w)
            }
            if (c.p25 != null && c.p75 != null) {
                drawLine(color, Offset(x(c.p25), y), Offset(x(c.p75), y), strokeWidth = 6 * dp, cap = StrokeCap.Round)
            }
            if (c.median != null) {
                drawLine(HarmonicColors.Ink, Offset(x(c.median), y - 6 * dp), Offset(x(c.median), y + 6 * dp), strokeWidth = 2.4f * dp)
            }
        }
    }
}

private fun DrawScope.triangle(at: Offset, size: Size, up: Boolean, color: Color) {
    val p = Path().apply {
        if (up) {
            moveTo(at.x + size.width / 2, at.y)
            lineTo(at.x + size.width, at.y + size.height)
            lineTo(at.x, at.y + size.height)
        } else {
            moveTo(at.x, at.y)
            lineTo(at.x + size.width, at.y)
            lineTo(at.x + size.width / 2, at.y + size.height)
        }
        close()
    }
    drawPath(p, color)
}

/** ▲ or ▼, filling its box. */
@Composable
internal fun Triangle(up: Boolean, color: Color, modifier: Modifier) {
    Canvas(modifier) { triangle(Offset.Zero, size, up, color) }
}

/** What a key's entry is drawn with. */
internal enum class KeySwatch { Current, Estimate, Range, Suggested, Median, Box, Whisker }

/** A key entry's 20 x 10 dp picture. */
@Composable
internal fun KeySwatchIcon(swatch: KeySwatch) {
    Canvas(Modifier.size(20.dp, 10.dp)) {
        val dp = density
        val mid = size.height / 2
        when (swatch) {
            KeySwatch.Current -> drawLine(HarmonicColors.Meta, Offset(0f, mid), Offset(size.width, mid), 1.4f * dp, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3 * dp, 3 * dp)))
            KeySwatch.Estimate -> drawLine(Blue, Offset(0f, mid), Offset(size.width, mid), 2.4f * dp)
            KeySwatch.Range -> drawRoundRect(Blue.copy(alpha = 0.24f), cornerRadius = CornerRadius(2 * dp))
            KeySwatch.Suggested -> {
                triangle(Offset(1 * dp, 1.5f * dp), Size(8 * dp, 7 * dp), up = true, Blue)
                triangle(Offset(11 * dp, 1.5f * dp), Size(8 * dp, 7 * dp), up = false, Blue)
            }
            KeySwatch.Median -> drawLine(HarmonicColors.Ink, Offset(10 * dp, 0f), Offset(10 * dp, size.height), 2.4f * dp)
            KeySwatch.Box -> drawLine(Blue, Offset(3 * dp, mid), Offset(17 * dp, mid), 6 * dp, cap = StrokeCap.Round)
            KeySwatch.Whisker -> {
                val w = 1.5f * dp
                drawLine(Blue, Offset(1 * dp, mid), Offset(19 * dp, mid), w)
                drawLine(Blue, Offset(1 * dp, 1 * dp), Offset(1 * dp, 9 * dp), w)
                drawLine(Blue, Offset(19 * dp, 1 * dp), Offset(19 * dp, 9 * dp), w)
            }
        }
    }
}
