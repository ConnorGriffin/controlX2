package com.harmonichq.glucose.notification

import com.harmonichq.glucose.Bound
import com.harmonichq.glucose.BuildConfig
import kotlin.math.roundToInt

/** What a Dexcom notification says about glucose. */
sealed interface Parsed {
    /** Not the Dexcom app's ongoing glucose notification: an alert, or another app. */
    data object NotGlucose : Parsed

    data class Reading(val mgdl: Int, val bound: Bound = Bound.NONE) : Parsed

    /** The notification says there is no reading now ("---"). */
    data object NoReading : Parsed

    /** A glucose notification whose text this parser does not understand. */
    data class Unreadable(val why: String) : Parsed
}

/**
 * Reads the glucose value from the Dexcom app's ongoing notification.
 *
 * The value sits in one text view of the notification's custom layout, possibly
 * with its unit and an arrow character beside it. Exactly one visible text may
 * read as a glucose number; none or several makes the notification unreadable.
 * When the notification has no custom layout, its title is read instead.
 */
object DexcomNotificationParser {
    private const val MGDL_PER_MMOL = 18.0182
    private val MGDL_RANGE = 40..400
    private val MMOL_RANGE = 2.2..22.2

    /** Arrows, invisible spaces, ≤ and ≥, which Dexcom may draw beside the number. */
    private val DECORATION = Regex("[\\u2190-\\u21FF\\u2700-\\u27BF\\u2900-\\u297F\\u2B00-\\u2BFF\\u00A0\\u2060\\u2264\\u2265]")
    private val UNIT = Regex("(?i)mmol/l|mg/dl")
    private val NUMBER = Regex("\\d{1,3}(?:[.,]\\d)?")
    private val NO_READING = Regex("-{2,}|—+")

    /** The emulator stand-in in `harmonic-dexcom-standin`, accepted in debug builds only. */
    const val STAND_IN_PACKAGE = "com.harmonichq.dexcomstandin"

    fun isDexcom(packageName: String) =
        packageName.startsWith("com.dexcom.") || (BuildConfig.DEBUG && packageName == STAND_IN_PACKAGE)

    fun parse(s: NotificationSnapshot): Parsed {
        if (!isDexcom(s.packageName) || !s.ongoing) return Parsed.NotGlucose

        val layoutTexts = s.parts.filter { it.where.startsWith("view:content/") && !it.where.endsWith("#desc") }
        val texts = layoutTexts.ifEmpty { s.parts.filter { it.where == "extra:android.title" } }
        if (texts.isEmpty()) {
            val failed = s.parts.any { it.where == NotificationTexts.INFLATE_FAILED + "content" }
            return Parsed.Unreadable(if (failed) "layout could not be drawn" else "no text")
        }

        val mmolHint = s.parts.any { it.text.contains("mmol", ignoreCase = true) }
        val cleaned = texts.map { cleanup(it.text) }

        val numbers = cleaned.filter { NUMBER.matches(it) }
        if (numbers.size == 1) return toReading(numbers[0], mmolHint)
        if (numbers.size > 1) return Parsed.Unreadable("${numbers.size} numbers")

        val words = cleaned.map { it.uppercase() }
        return when {
            "LOW" in words -> Parsed.Reading(MGDL_RANGE.first, Bound.BELOW)
            "HIGH" in words -> Parsed.Reading(MGDL_RANGE.last, Bound.ABOVE)
            cleaned.any { NO_READING.matches(it) } -> Parsed.NoReading
            else -> Parsed.Unreadable("no number")
        }
    }

    private fun cleanup(text: String) = text.replace(DECORATION, " ").replace(UNIT, " ").trim()

    private fun toReading(number: String, mmolHint: Boolean): Parsed {
        val value = number.replace(',', '.').toDouble()
        val isMmol = number.contains('.') || number.contains(',') || mmolHint
        return if (isMmol) {
            if (value !in MMOL_RANGE) Parsed.Unreadable("mmol/L out of range")
            else Parsed.Reading((value * MGDL_PER_MMOL).roundToInt())
        } else {
            val mgdl = value.toInt()
            if (mgdl !in MGDL_RANGE) Parsed.Unreadable("mg/dL out of range") else Parsed.Reading(mgdl)
        }
    }
}
