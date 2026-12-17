package com.harmonichq.ui.insights

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.exp

/** An engine for tests: it serves what it is told and records every write the screens make. */
class FakeInsights(answers: InsightsAnswers? = Made.patternFirst) : InsightsLink {
    override var answers by mutableStateOf(answers)
    override var updating by mutableStateOf(false)
    var refreshes = 0
    val writes = mutableListOf<String>()

    override fun refresh() { refreshes++ }
    /** The engine's clock, for the decision time a snooze records. */
    var now = "2026-12-17 09:00:00"

    override fun snooze(subject: String) {
        writes += "snooze $subject"
        set(subject) { it.copy(setAside = true, queued = false, decidedAt = now) }
    }

    override fun restore(subject: String) {
        writes += "restore $subject"
        set(subject) { it.copy(setAside = false, queued = true, decidedAt = null) }
    }

    /** Shows a write at once, as the engine will leave its candidate. */
    private fun set(subject: String, change: (Candidate) -> Candidate) {
        val a = answers ?: return
        answers = a.copy(guidance = Guidance(a.guidance.candidates.map { if (it.subject == subject) change(it) else it }))
    }
    override fun done(subject: String) { writes += "done $subject" }
    override fun endTrial(trialId: String) { writes += "end $trialId" }
}

/**
 * Made-up answers in the engine's shapes, as the design pictures draw them (`mockups/now.py`,
 * u1-queue and u2-open). Every number is made up.
 */
object Made {
    private fun bump(m: Int, centre: Double, width: Double) = exp(-((m - centre) / width).let { it * it })

    /** 5-minute bins over [window], a median curve with a band [spread] each side. */
    private fun bins(window: IntRange, spread: Double, median: (Int) -> Double) =
        window.step(5).map { m -> median(m).let { TraceBin(m, it, it - spread, it + spread) } }

    private val mealWindow = -30..240

    /** Highs after meals: Peak 231 against Typical's 160. */
    private val highsAfterMeals = CaseFile(
        Traces(
            anchor = "bolus",
            windowMin = -30 to 240,
            pattern = bins(mealWindow, 24.0) { 141 + 90 * bump(it, 95.0, 68.0) + 14 * bump(it, 220.0, 60.0) },
            typical = bins(mealWindow, 22.0) { 124 + 36 * bump(it, 125.0, 75.0) },
        ),
    )

    /** Highs after treating lows: Peak 83 over Typical's. */
    private val highsAfterTreatingLows = CaseFile(
        Traces(
            anchor = "nadir",
            windowMin = -30 to 180,
            pattern = bins(-30..180, 26.0) { 64 + 183 * bump(it, 95.0, 55.0) },
            typical = bins(-30..180, 22.0) { 64 + 100 * bump(it, 100.0, 60.0) },
        ),
    )

    /** Lows after meals: Nadir 68 under Typical's. */
    private val lowsAfterMeals = CaseFile(
        Traces(
            anchor = "bolus",
            windowMin = -30 to 240,
            pattern = bins(mealWindow, 18.0) { 150 - 88 * bump(it, 170.0, 50.0) },
            typical = bins(mealWindow, 20.0) { 150 - 20 * bump(it, 170.0, 60.0) },
        ),
    )

    private fun pattern(key: String, title: String, chip: String, count: Int, of: Int, noun: String) =
        FindingRow("pattern:$key", "pattern", title, chips = listOf(chip, noun), countSentences = listOf(CountSentence(count, of, noun)))

    private fun candidate(subject: String, kind: String, title: String, priority: Int, queued: Boolean = true, units: String? = null) =
        Candidate(subject, kind, title, units = units, priority = priority, queued = queued, admitted = queued)

    /** Basal 4 to 7:30 AM, 1.80 → 1.44 U/h: an estimate of 0.96 in 0.79 to 1.51 from 25 nights. */
    private val basalSlot = BasalSlot(
        slot = 8,
        current = 1.8,
        recommended = 1.44,
        days = 25,
        estimate = Estimate(0.9635, 0.7875, 1.514, wide = true),
        nightRoster = listOf(.12, .2, .2, .31, .45, .58, .7, .82, .9, .96, .96, 1.0, 1.3, 1.36, 1.42, 1.5, 1.62, 1.7, 1.78, 1.86, 1.95, 2.05, 2.05, 2.12, 2.3)
            .mapIndexed { i, rate -> Night("2026-11-%02d".format(i + 1), rate) },
    )

    private fun answers(basalFirst: Boolean, highsAfterMealsCount: Pair<Int, Int>, watched: Boolean) = InsightsAnswers(
        guidance = Guidance(
            listOf(
                candidate("setting:basal_rate", "setting", "Basal", priority = 97, queued = basalFirst, units = "U/h"),
                // Not admitted: the engine queues no carb ratio move.
                candidate("setting:carb_ratio", "setting", "Carb ratio", priority = 0, queued = false, units = "g/U"),
                candidate("pattern:highs_after_meals", "pattern", "Highs after meals", priority = 91),
                candidate("pattern:highs_after_treating_lows", "pattern", "Highs after treating lows", priority = 30),
                candidate("pattern:lows_after_meals", "pattern", "Lows after meals", priority = 9),
                candidate("pattern:lows_after_correcting_highs", "pattern", "Lows after correcting highs", priority = 5),
            ),
        ),
        findings = Findings(
            rows = listOf(
                pattern("highs_after_meals", "Highs after meals", "highs", highsAfterMealsCount.first, highsAfterMealsCount.second, "meals"),
                pattern("highs_after_treating_lows", "Highs after treating lows", "highs", 8, 25, "lows"),
                pattern("lows_after_meals", "Lows after meals", "lows", 6, 137, "meals"),
                pattern("lows_after_correcting_highs", "Lows after correcting highs", "lows", 2, 25, "lows"),
                FindingRow("basal:240-450", "setting", "Basal", chips = listOf("lows"), parameter = "basal_rate", span = Span(240, 450), members = listOf(SettingMember(240), SettingMember(270))),
            ),
            outcomePatterns = listOf(
                OutcomePattern("highs_after_meals", "Highs after meals"),
                OutcomePattern("highs_after_treating_lows", "Highs after treating lows"),
                OutcomePattern("lows_after_meals", "Lows after meals"),
                OutcomePattern("lows_after_correcting_highs", "Lows after correcting highs"),
            ),
        ),
        analyze = Analyze(basal = listOf(basalSlot)),
        // Lows after correcting highs has no case file, so its row prints no Nadir.
        cases = mapOf(
            "highs_after_meals" to highsAfterMeals,
            "highs_after_treating_lows" to highsAfterTreatingLows,
            "lows_after_meals" to lowsAfterMeals,
        ),
        changes = if (watched) watching else Changes(),
    )

    private val beforeNights = listOf(142, 138, 134, 128, 122, 118, 114, 108, 102, 96, 92, 88, 86)
    private val afterNights = listOf(114, 116, 113, 114, 116, 119, 117, 122, 132, 128, 126, 125, 130)
    private fun arm(episodes: Int, medians: List<Int>) =
        ArmTrace(episodes, medians.mapIndexed { i, g -> ArmBin(i * 15, g.toDouble(), g - 20.0, g + 20.0) })

    /** Basal 2 to 5 AM, 1.80 → 1.00 U/h, day 6 of 14: 55 nights before, 5 after. */
    private val trial = Trial(
        id = "basal_rate-02-00-20261111000000",
        parameter = "basal_rate",
        before = 1.8,
        after = 1.0,
        block = 120 to 300,
        changedAt = "2026-11-11 00:00:00",
        state = "maturing",
        maturing = Maturing(daysElapsed = 6, daysRequired = 14),
        reassessment = Comparison(
            outcomes = listOf(
                OutcomeRow("tir", "%", 91.6, 98.3),
                OutcomeRow("tbr", "%", 5.8, 1.7),
                OutcomeRow("tar", "%", 2.6, 0.0),
                OutcomeRow("mean", "mg/dL", 114.6, 122.6),
                OutcomeRow("gmi", "%", 6.1, 6.2),
            ),
            before = arm(55, beforeNights),
            after = arm(5, afterNights),
        ),
    )

    /** The engine's admission while the Trial matures: active, and End not yet accepted. */
    private val watching = Changes(activeId = trial.id, activeKind = "trial", canFinishTrial = false, trials = listOf(trial))

    /** u1-queue: the watched change, then Highs after meals open first. */
    val patternFirst = answers(basalFirst = false, highsAfterMealsCount = 43 to 137, watched = true)

    /** u2-open, left: the basal suggestion open first, nothing watched. */
    val settingFirst = answers(basalFirst = true, highsAfterMealsCount = 41 to 136, watched = false)

    /** Earlier Trials: one the engine judged better, one unclear, one worse. */
    private val previousTrials = listOf(
        Triple(Triple("basal_rate-00-00-20261014000000", 0 to 120, 0.95 to 0.85), "2026-10-14 00:00:00", "favorable"),
        Triple(Triple("carb_ratio-11-00-20260920000000", 660 to 840, 9.0 to 8.0), "2026-09-20 00:00:00", "unclear"),
        Triple(Triple("basal_rate-05-00-20260902000000", 300 to 480, 1.25 to 1.4), "2026-09-02 00:00:00", "concerning"),
    ).map { (t, at, verdict) ->
        val (id, block, values) = t
        Trial(
            id = id, parameter = id.substringBefore('-'), before = values.first, after = values.second, block = block,
            changedAt = at, state = "complete", maturing = Maturing(14, 14),
            targetMetrics = listOf("tbr"), ending = Ending(listOf(Assessed("tbr", verdict))),
        )
    }

    /**
     * u3-more: the watched change and three earlier ones, and Lows after meals snoozed on
     * 17 Dec, so until 31 Dec.
     */
    val withLists = patternFirst.copy(
        guidance = Guidance(patternFirst.guidance.candidates.map {
            if (it.subject == "pattern:lows_after_meals") it.copy(queued = false, setAside = true, decidedAt = "2026-12-17 08:40:00") else it
        }),
        changes = watching.copy(trials = listOf(trial) + previousTrials),
    )

    /** The Trial has every day it needs, and the engine accepts End. */
    val matured = patternFirst.copy(
        changes = watching.copy(canFinishTrial = true, trials = listOf(trial.copy(state = "complete", maturing = Maturing(16, 14)))),
    )
}
