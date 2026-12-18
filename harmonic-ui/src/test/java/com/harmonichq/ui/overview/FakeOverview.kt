package com.harmonichq.ui.overview

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.LocalDateTime

/**
 * An engine for tests: it answers what it is told, and counts the times the page asks again.
 * [answers] is Compose state, so a test can land a window's answer while the page is open.
 */
class FakeOverview(answers: Map<Window, OverviewAnswer> = MadeOverview.all) : OverviewLink {
    val answers = mutableStateMapOf<Window, OverviewAnswer>().apply { putAll(answers) }
    var refreshes = 0
    override var updating by mutableStateOf(false)

    override fun answer(window: Window) = answers[window]
    override fun refresh() { refreshes++ }
}

/**
 * Made-up Overview answers, in the engine's shapes. The 14 days print exactly the numbers
 * `mockups/now/o4-overview.png` and `o5-lower.png` draw; 30 and 90 days are other made-up numbers.
 */
object MadeOverview {
    val all get() = Window.entries.associateWith { answer(it) }

    fun answer(window: Window) = when (window) {
        Window.Days14 -> fourteen
        Window.Days30 -> thirty
        Window.Days90 -> ninety
    }

    private val fourteen by lazy { OverviewAnswer(
        outcomes = outcomes(
            14, LocalDateTime.of(2025, 5, 11, 23, 55), LocalDateTime.of(2025, 5, 25, 23, 55),
            metrics(tir = 77.1, tbr1 = 2.6, tbr2 = 1.0, tar1 = 20.3, tar2 = 1.5, mean = 143.6, gmi = 6.7, cv = 31.2),
            metrics(tir = 71.9, tbr1 = 1.8, tbr2 = 0.7, tar1 = 26.3, tar2 = 3.6, mean = 156.0, gmi = 7.0, cv = 30.2),
        ),
        timeOfDay = profile(lift = 0.0),
        basal = basal(),
        mealSize = MealSize(
            horizonHours = 3,
            sizes = listOf(
                size(null, 25, 75, MealLine(49.0, 20.0, 80.0), 55, MealLine(32.0, 18.0, 49.0)),
                size(25, 40, 123, MealLine(64.0, 22.0, 90.0), 74, MealLine(39.0, 25.0, 56.0)),
                size(40, 60, 63, MealLine(63.0, 31.0, 110.0), 40, MealLine(31.0, 17.0, 48.0)),
                size(60, null, 6, MealLine(68.0, 63.0, 81.0), 1, MealLine(-6.0, -6.0, -6.0)),
            ),
        ),
        insulin = Insulin(
            deliveryDays = 14,
            dailyDose = 58.47,
            basal = InsulinPart(27.62, 0.4724),
            bolus = InsulinPart(30.85, 0.5276),
            boluses = Boluses(9.214, BolusCount(5.714, 0.6202), BolusCount(3.5, 0.3798)),
            carbsGrams = 190.14,
            byType = ByType(
                food = InsulinPart(20.38, 0.6606),
                correction = InsulinPart(3.25, 0.1053),
                override = InsulinPart(3.08, 0.0997),
                controlIq = InsulinPart(4.14, 0.1344),
            ),
            byMethod = ByMethod(
                standard = InsulinPart(25.87, 0.8386),
                extended = InsulinPart(0.49, 0.0158),
                quick = InsulinPart(0.35, 0.0113),
                controlIq = InsulinPart(4.14, 0.1344),
            ),
        ),
    ) }

    private val thirty by lazy { fourteen.copy(
        outcomes = outcomes(
            30, LocalDateTime.of(2025, 4, 25, 23, 55), LocalDateTime.of(2025, 5, 25, 23, 55),
            metrics(tir = 74.3, tbr1 = 2.9, tbr2 = 1.1, tar1 = 22.8, tar2 = 2.4, mean = 149.2, gmi = 6.9, cv = 32.4),
            metrics(tir = 70.6, tbr1 = 2.2, tbr2 = 0.8, tar1 = 27.2, tar2 = 3.9, mean = 157.8, gmi = 7.1, cv = 31.0),
        ),
        timeOfDay = profile(lift = 6.0),
        mealSize = fourteen.mealSize.copy(
            sizes = listOf(
                size(null, 25, 161, MealLine(52.0, 24.0, 79.0), 118, MealLine(30.0, 16.0, 47.0)),
                size(25, 40, 262, MealLine(61.0, 27.0, 88.0), 160, MealLine(37.0, 23.0, 54.0)),
                size(40, 60, 131, MealLine(66.0, 33.0, 104.0), 86, MealLine(33.0, 19.0, 50.0)),
                size(60, null, 14, MealLine(71.0, 55.0, 92.0), 8, MealLine(38.0, 24.0, 55.0)),
            ),
        ),
        insulin = fourteen.insulin.copy(deliveryDays = 30, dailyDose = 57.214, basal = InsulinPart(27.105, 0.4737), bolus = InsulinPart(30.109, 0.5263), carbsGrams = 184.6),
    ) }

    private val ninety by lazy { fourteen.copy(
        outcomes = outcomes(
            90, LocalDateTime.of(2025, 2, 24, 23, 55), LocalDateTime.of(2025, 5, 25, 23, 55),
            metrics(tir = 71.8, tbr1 = 3.1, tbr2 = 1.2, tar1 = 25.1, tar2 = 3.0, mean = 153.9, gmi = 7.0, cv = 33.0),
            metrics(tir = 68.4, tbr1 = 3.4, tbr2 = 1.3, tar1 = 28.2, tar2 = 4.4, mean = 160.1, gmi = 7.2, cv = 33.8),
        ),
        timeOfDay = profile(lift = 12.0),
        insulin = fourteen.insulin.copy(deliveryDays = 90, dailyDose = 55.982, basal = InsulinPart(26.874, 0.4801), bolus = InsulinPart(29.108, 0.5199), carbsGrams = 178.3),
    ) }

    /** 14 days with nothing in the period before: every figure without its change. */
    val noPrevious by lazy {
        fourteen.copy(
            outcomes = fourteen.outcomes.copy(
                previous = Previous(14, null, null, Metrics(null, null, null, null, null, null, null, null, nReadings = 0)),
            ),
        )
    }

    /** A window with no readings, no basal estimate, no meal and no day with delivery. */
    val nothing by lazy {
        val none = InsulinPart(null, null)
        OverviewAnswer(
            outcomes = Outcomes(
                14, null, null, Metrics(null, null, null, null, null, null, null, null, nReadings = 0),
                Previous(14, null, null, Metrics(null, null, null, null, null, null, null, null, nReadings = 0)),
            ),
            timeOfDay = TimeOfDay(70, 180, pooled = null),
            basal = basal().map { it.copy(estimate = null, assertsMove = false, direction = null) },
            mealSize = MealSize(3, fourteen.mealSize.sizes.map { MealSizeRow(it.carbsFrom, it.carbsTo, 0, MealLine(null, null, null), 0, MealLine(null, null, null)) }),
            insulin = Insulin(0, null, none, none, Boluses(null, BolusCount(null, null), BolusCount(null, null)), null, ByType(none, none, none, none), ByMethod(none, none, none, none)),
        )
    }

    private fun outcomes(days: Int, start: LocalDateTime, end: LocalDateTime, now: Metrics, before: Metrics) = Outcomes(
        windowDays = days, spanStart = start, spanEnd = end, metrics = now,
        previous = Previous(days, start.minusDays(days.toLong()), end.minusDays(days.toLong()), before),
    )

    private fun metrics(tir: Double, tbr1: Double, tbr2: Double, tar1: Double, tar2: Double, mean: Double, gmi: Double, cv: Double) =
        Metrics(tir, tbr1, tbr2, tar1, tar2, mean, gmi, cv, nReadings = 3843)

    private fun size(from: Int?, to: Int?, count: Int, climb: MealLine, at3hCount: Int, at3h: MealLine) =
        MealSizeRow(from, to, count, climb, at3hCount, at3h)

    /** The day's median as the picture draws it: through these hours and levels, eased between them. */
    private val knots = listOf(0.0 to 132.0, 3.0 to 108.0, 5.5 to 96.0, 8.0 to 120.0, 10.0 to 158.0, 12.0 to 146.0, 14.8 to 196.0, 16.5 to 164.0, 18.3 to 118.0, 20.2 to 178.0, 22.4 to 134.0, 24.0 to 132.0)

    private fun median(hour: Double): Double {
        val (a, b) = knots.zipWithNext().first { (a, b) -> hour >= a.first && hour <= b.first }
        var f = (hour - a.first) / (b.first - a.first)
        f = f * f * (3 - 2 * f)
        return a.second + (b.second - a.second) * f
    }

    private fun profile(lift: Double) = TimeOfDay(
        targetLow = 70,
        targetHigh = 180,
        pooled = Pooled(
            binMinutes = 15,
            bins = (0 until 96).map { i ->
                val m = median((i * 15 + 7.5) / 60) + lift
                val spread = (m - 90) * 0.16
                ProfileBin(
                    minute = i * 15, median = m,
                    p10 = m - 36, p25 = m - 17, p75 = m + 20 + spread, p90 = minOf(258.0, m + 46 + spread),
                    supported = true,
                )
            },
        ),
    )

    private val current = List(10) { 1.0 } + List(12) { 1.4 } + List(10) { 1.2 } + List(10) { 1.25 } + List(6) { 1.05 }
    private val estimate = listOf(1.1, 1.15, 1.18, 1.14, 1.08, 1.02, 1.06, 1.0, 1.0, 1.0, .73, .75, .86, 1.12, 1.38) +
        List(7) { 1.4 } + List(6) { 1.2 } + listOf(1.39, 1.71, 1.2, 1.2) + List(5) { 1.25 } +
        listOf(1.18, 1.14, 1.18, 1.25, 1.25) + List(3) { 1.05 } + listOf(.75, 1.19, 1.08)
    private val range = mapOf(
        0 to (1.05 to 1.18), 1 to (1.08 to 1.2), 2 to (1.05 to 1.24), 3 to (1.05 to 1.2), 4 to (1.02 to 1.14),
        5 to (.93 to 1.18), 6 to (.94 to 1.16), 7 to (.86 to 1.04), 8 to (.76 to 1.02), 9 to (.82 to 1.02),
        10 to (.56 to .94), 11 to (.63 to .85), 12 to (.65 to .98), 13 to (.94 to 1.21), 14 to (1.3 to 1.4),
        29 to (1.22 to 1.72), 32 to (1.12 to 1.26), 33 to (.73 to 1.25), 34 to (.77 to 1.25), 35 to (1.08 to 1.25),
        36 to (1.2 to 1.26), 37 to (.93 to 1.24), 38 to (1.1 to 1.22), 39 to (.87 to 1.22), 41 to (1.24 to 1.33),
        42 to (.8 to 1.05), 43 to (.66 to 1.05), 44 to (.67 to 1.05), 45 to (.53 to 1.05), 46 to (.98 to 1.22), 47 to (.95 to 1.24),
    )

    private fun basal() = (0 until 48).map { i ->
        val e = estimate[i]
        val (lo, hi) = range[i] ?: (e to e)
        val move = when (i) {
            in 0..3 -> "raise"
            in 10..13, 38 -> "lower"
            else -> null
        }
        BasalSlot(slot = i, current = current[i], estimate = BasalEstimate(e, lo, hi), assertsMove = move != null, direction = move)
    }
}
