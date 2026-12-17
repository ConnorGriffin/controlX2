package com.harmonichq.ui.overview

import androidx.compose.ui.graphics.Color
import com.harmonichq.ui.theme.HarmonicColors
import java.time.LocalDateTime
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * The top of Overview as it prints, read from one window's [OverviewAnswer] as the website's
 * Overview reads it (`frontend/ui/overview-model.ts`): the engine's figures in their formats, the
 * 54–69 and 181–250 ranges as the differences of the nested levels it serves, and each change
 * against the period before.
 */
internal class OverviewNumbers(answer: OverviewAnswer) {
    private val now = answer.outcomes.metrics
    private val before = answer.outcomes.previous.metrics

    /** The window holds readings; without them the bar gives way to "No data". */
    val hasReadings = now.tir != null

    val span: String? = span(answer.outcomes.spanStart, answer.outcomes.spanEnd)

    val bands = Bands(
        veryLow = Band("<54", now.tbrLvl2, HarmonicColors.GlucoseVeryLow),
        low = Band("54–69", minus(now.tbrLvl1, now.tbrLvl2), HarmonicColors.GlucoseLow),
        inRange = Band("70–180", now.tir, HarmonicColors.GlucoseInRange),
        high = Band("181–250", minus(now.tarLvl1, now.tarLvl2), HarmonicColors.GlucoseHigh),
        veryHigh = Band(">250", now.tarLvl2, HarmonicColors.GlucoseVeryHigh),
    )

    val inRange = figure(now.tir, before.tir, ::tenths, better = Way.Up)
    val below70 = figure(now.tbrLvl1, before.tbrLvl1, ::tenths, better = Way.Down)
    val above180 = figure(now.tarLvl1, before.tarLvl1, ::tenths, better = Way.Down)
    val mean = figure(now.meanGlucose, before.meanGlucose, ::whole, better = Way.Down)
    val gmi = figure(now.gmi, before.gmi, ::tenths, better = Way.Down)
    val cv = figure(now.cv, before.cv, ::tenths, better = Way.Down)
}

private enum class Way { Up, Down }

private fun minus(a: Double?, b: Double?) = if (a == null || b == null) null else a - b

/** A metric as printed, and its change against the period before when both are served. */
private fun figure(value: Double?, previous: Double?, format: (Double?) -> String, better: Way): Figure {
    if (value == null || previous == null) return Figure(format(value), null)
    val amount = format(abs(value - previous))
    if (amount == format(0.0)) return Figure(format(value), Change(null, null, amount))
    val up = value > previous
    return Figure(format(value), Change(up, up == (better == Way.Up), amount))
}

/** A printed figure and its change, if any. */
internal data class Figure(val value: String, val change: Change?)

/**
 * A change as printed: [up] is ▲ (true) or ▼ (false), or neither when it prints as zero; [good]
 * whether that way is better for the metric.
 */
internal data class Change(val up: Boolean?, val good: Boolean?, val amount: String)

internal data class Band(val name: String, val percent: Double?, val color: Color) {
    val printed get() = tenths(percent)
}

internal data class Bands(val veryLow: Band, val low: Band, val inRange: Band, val high: Band, val veryHigh: Band)

/** "11 to 25 May", or "27 Apr to 11 May" across months; null when the window holds no readings. */
private fun span(start: LocalDateTime?, end: LocalDateTime?): String? {
    if (start == null || end == null) return null
    val month = { d: LocalDateTime -> d.month.getDisplayName(java.time.format.TextStyle.SHORT, Locale.UK).take(3) }
    return if (start.month == end.month && start.year == end.year) {
        "${start.dayOfMonth} to ${end.dayOfMonth} ${month(end)}"
    } else {
        "${start.dayOfMonth} ${month(start)} to ${end.dayOfMonth} ${month(end)}"
    }
}

// --- Formats, as the website prints them -----------------------------------------------------------

/** What the page prints where the engine serves no figure. */
internal const val NONE = "–"

/** One decimal place. */
internal fun tenths(v: Double?) = if (v == null) NONE else String.format(Locale.US, "%.1f", v)

/** A whole number, rounded half up. */
internal fun whole(v: Double?) = if (v == null) NONE else Math.round(v).toString()

/** A whole number with its sign: "+49". */
internal fun signed(v: Double?): String {
    if (v == null) return NONE
    val n = Math.round(v)
    return if (n > 0) "+$n" else n.toString()
}

/** A share of 0 to 1 as a whole percent: "47%". */
internal fun percent(share: Double?) = if (share == null) NONE else "${(share * 100).roundToLong()}%"

/** An insulin amount in units, in hundredths as every insulin amount on the phone. */
internal fun units(v: Double?) = if (v == null) NONE else String.format(Locale.US, "%.2f", v)

/** A count a day: boluses. */
internal fun count(v: Double?) = tenths(v)

/** "75 meals", "1 meal". */
internal fun meals(n: Int) = if (n == 1) "1 meal" else "$n meals"

/** A meal size's name from its bounds: "<25 g", "25–39 g", "60 g+". */
internal fun sizeName(row: MealSizeRow): String = when {
    row.carbsFrom == null && row.carbsTo != null -> "<${row.carbsTo} g"
    row.carbsTo == null && row.carbsFrom != null -> "${row.carbsFrom} g+"
    else -> "${row.carbsFrom}–${(row.carbsTo ?: 0) - 1} g"
}
