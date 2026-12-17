package com.harmonichq.bolus

import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Works out a bolus with the pump's own calculator, PumpX2's, as ControlX2's
 * Bolus window uses it. The Bolus panel asks it, and so will the watch's
 * `quote` message. In the app it is ControlX2's calculator over the pump's
 * current bolus settings; there is never a second copy of the dose math.
 */
fun interface BolusQuotes {
    /**
     * A bolus for [carbs] grams at [bloodSugar] mg/dL, or null when the pump
     * has not given its bolus settings. With no blood sugar the dose is for
     * the carbs alone: no correction, and nothing taken off for insulin on board.
     */
    suspend fun quote(carbs: Int, bloodSugar: Int?): Quote?
}

/**
 * A bolus worked out for [carbs] and [bloodSugar], in tenths of a unit, as the
 * system spec's messages carry it. [forCarbs], [forBloodSugar] and [onBoard]
 * are the recap's three lines, each as the calculator has it: [forBloodSugar]
 * is the correction it applied, nothing when insulin on board holds the
 * correction back, and [onBoard] is the insulin on board the pump reports,
 * taken off (so never more than nothing). Like the pump's own screen, the
 * lines need not add up to [tenths].
 *
 * [carbRatio] (thousandths of a gram per unit), [target] (mg/dL) and
 * [correctionFactor] (mg/dL per unit) are the pump's, exactly as it reports them.
 */
data class Quote(
    val carbs: Int,
    val bloodSugar: Int?,
    val tenths: Int,
    val forCarbs: Int,
    val forBloodSugar: Int,
    val onBoard: Int,
    val carbRatio: Long,
    val target: Int,
    val correctionFactor: Int,
) {
    companion object {
        /**
         * The quote for the calculator's answer: [total] units, [fromCarbs] for
         * the carbs, [correction] as it applied it, and [onBoard] as it took it
         * off (zero or less). The dose is rounded down to the tenth, so a quote
         * never gives more than the calculator worked out; the lines are each
         * rounded to the nearest tenth.
         */
        fun of(
            carbs: Int,
            bloodSugar: Int?,
            total: Double,
            fromCarbs: Double,
            correction: Double,
            onBoard: Double,
            carbRatio: Long,
            target: Int,
            correctionFactor: Int,
        ): Quote {
            // A hair over, so 6.7 worked out as 6.6999... stays 6.7.
            val tenths = floor(total * 10 + 1e-6).toInt().coerceAtLeast(0)
            return Quote(
                carbs, bloodSugar, tenths, tenthsOf(fromCarbs), tenthsOf(correction), tenthsOf(onBoard),
                carbRatio = carbRatio, target = target, correctionFactor = correctionFactor,
            )
        }

        private fun tenthsOf(units: Double) = (units * 10).roundToInt()
    }
}
