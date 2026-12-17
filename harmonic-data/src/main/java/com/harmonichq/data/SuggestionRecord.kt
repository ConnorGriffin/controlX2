package com.harmonichq.data

import android.content.Context
import com.harmonichq.ui.day.DayAnswer
import org.json.JSONObject
import java.io.File
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Suggested boluses' record on the phone: one JSON line per offer, delivery, dismissal and lapse,
 * with oref0's answer at that moment (docs/oref0.md). The phone writes it; Day reads which
 * boluses were delivered suggestions, to name them "Suggested".
 */
object SuggestionRecord {
    fun file(context: Context) = File(context.filesDir, "harmonic-suggestions/runs.jsonl")

    fun append(context: Context, line: JSONObject) {
        val f = file(context)
        f.parentFile?.mkdirs()
        f.appendText(line.toString() + "\n")
    }

    /** The suggestions the pump took: when each was sent (epoch ms) and its hundredths. */
    fun delivered(context: Context): List<Pair<Long, Int>> {
        val f = file(context)
        if (!f.exists()) return emptyList()
        return f.readLines().mapNotNull { runCatching { JSONObject(it) }.getOrNull() }
            .filter { it.optString("kind") == "delivered" && it.optString("outcome") == "sent" }
            .map { it.getLong("t") to it.getInt("hundredths") }
    }

    /**
     * [day] with each bolus that was a delivered suggestion marked: the same amount, given within
     * [MATCH_MS] after it was sent. [zone] is the pump's, whose wall clock the day's times are on.
     */
    fun mark(day: DayAnswer, delivered: List<Pair<Long, Int>>, zone: ZoneId): DayAnswer {
        if (delivered.isEmpty()) return day
        val boluses = day.timeline.boluses.map { b ->
            val at = b.t.atZone(zone).toInstant().toEpochMilli()
            val match = delivered.any { (sent, h) -> at - sent in -MATCH_MS..MATCH_MS && abs((b.insulin * 100).roundToInt() - h) <= 1 }
            if (match && (b.carbs ?: 0.0) <= 0.0) b.copy(suggested = true) else b
        }
        return day.copy(timeline = day.timeline.copy(boluses = boluses))
    }

    /** A delivered suggestion and its bolus are at most this far apart. */
    private const val MATCH_MS = 3 * 60_000L

}
