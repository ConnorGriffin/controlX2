package com.harmonichq.data

import com.harmonichq.ui.day.Bolus
import com.harmonichq.ui.day.DayAnswer
import com.harmonichq.ui.day.InsulinTotals
import com.harmonichq.ui.day.Timeline
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Day names a bolus "Suggested" only when it is the amount of a delivered suggestion, given just after it was sent. Made-up times. */
class SuggestionRecordTest {
    private val zone = ZoneId.of("America/Phoenix")
    private val sent = LocalDateTime.of(2026, 5, 25, 10, 20).atZone(zone).toInstant().toEpochMilli()

    private fun day(vararg b: Bolus, totals: InsulinTotals? = null) = DayAnswer(LocalDate.of(2026, 5, 25), Timeline(emptyList(), b.toList(), emptyList(), emptyList(), emptyList(), totals), emptyList(), emptyList())

    @Test fun theSuggestionsBolusIsMarked() {
        val day = day(
            Bolus(LocalDateTime.of(2026, 5, 25, 10, 21), 0.30, null, null, false),
            Bolus(LocalDateTime.of(2026, 5, 25, 10, 21), 0.45, null, null, false),
            Bolus(LocalDateTime.of(2026, 5, 25, 10, 40), 0.30, null, null, false),
            Bolus(LocalDateTime.of(2026, 5, 25, 10, 21), 0.30, 20.0, null, false),
        )
        val marked = SuggestionRecord.mark(day, listOf(sent to 30), zone).timeline.boluses.map { it.suggested }
        assertEquals(listOf(true, false, false, false), marked)
    }

    @Test fun theSuggestionsUnitsLeaveCorrectionForSuggested() {
        val day = day(
            Bolus(LocalDateTime.of(2026, 5, 25, 10, 21), 0.30, null, null, false),
            Bolus(LocalDateTime.of(2026, 5, 25, 12, 0), 1.10, null, null, false),
            totals = InsulinTotals(basal = 20.0, meal = 10.0, correction = 1.40, controlIqBolus = 2.0, total = 33.40, basalProgrammed = null),
        )
        val totals = SuggestionRecord.mark(day, listOf(sent to 30), zone).timeline.insulinTotals!!
        assertEquals(1.10, totals.correction, 1e-9)
        assertEquals(0.30, totals.suggested, 1e-9)
        assertEquals(33.40, totals.total, 1e-9)
    }
}
