package com.harmonichq.data

import com.harmonichq.data.PreBolusRecord.Line
import com.harmonichq.ui.day.Bolus
import com.harmonichq.ui.day.DayAnswer
import com.harmonichq.ui.day.Timeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Which pre-bolus is pending, when it lapses, and how Day names it. Made-up times and doses. */
class PreBolusRecordTest {
    private val zone = ZoneId.of("America/Phoenix")
    private val sent = LocalDateTime.of(2026, 5, 25, 12, 54).atZone(zone).toInstant().toEpochMilli()
    private val min = 60_000L
    private val start = Line("start", "p1", sent, 308, 80, 88)

    @Test fun aStartIsPendingForThirtyMinutes() {
        assertEquals("p1", PreBolusRecord.pending(listOf(start), sent + 29 * min)?.id)
        assertNull(PreBolusRecord.pending(listOf(start), sent + 30 * min))
    }

    @Test fun itLapsesOnceAtThirtyMinutes() {
        assertEquals(emptyList<Line>(), PreBolusRecord.lapsed(listOf(start), sent + 29 * min))
        val lapsed = PreBolusRecord.lapsed(listOf(start), sent + 45 * min)
        assertEquals(listOf(Line("lapsed", "p1", sent + 30 * min)), lapsed)
        assertEquals(emptyList<Line>(), PreBolusRecord.lapsed(listOf(start) + lapsed, sent + 50 * min))
    }

    @Test fun xEndsItAndUndoBringsItBack() {
        val ended = listOf(start, Line("ended", "p1", sent + 5 * min))
        assertNull(PreBolusRecord.pending(ended, sent + 6 * min))
        assertEquals(emptyList<Line>(), PreBolusRecord.lapsed(ended, sent + 45 * min))
        assertEquals("p1", PreBolusRecord.pending(ended + Line("undone", "p1", sent + 5 * min), sent + 6 * min)?.id)
    }

    @Test fun finishEndsIt() {
        assertNull(PreBolusRecord.pending(listOf(start, Line("finish", "p1", sent + 18 * min, 362, 45, 88, minutes = 18)), sent + 19 * min))
    }

    @Test fun aLineSurvivesTheFile() {
        val finish = Line("finish", "p1", sent + 18 * min, 362, carbs = 45, preBolusLine = 88, minutes = 18)
        assertEquals(listOf(start, finish), listOf(start, finish).map { PreBolusRecord.parse(org.json.JSONObject(PreBolusRecord.json(it).toString())) })
    }

    @Test fun dayMarksThePreBolusWithTheMinutesToItsMeal() {
        val day = DayAnswer(
            LocalDate.of(2026, 5, 25),
            Timeline(emptyList(), listOf(
                Bolus(LocalDateTime.of(2026, 5, 25, 12, 55), 3.08, null, 212.0, false),
                Bolus(LocalDateTime.of(2026, 5, 25, 13, 12), 3.62, 45.0, 96.0, false),
                Bolus(LocalDateTime.of(2026, 5, 25, 15, 0), 3.08, null, null, false),
            ), emptyList(), emptyList(), emptyList(), null),
            emptyList(), emptyList(),
        )
        val finished = listOf(start, Line("finish", "p1", sent + 18 * min, 362, carbs = 45, preBolusLine = 88, minutes = 18))
        assertEquals(listOf(true to 18, false to null, false to null), PreBolusRecord.mark(day, finished, zone).timeline.boluses.map { it.preBolus to it.minutes })
        assertEquals(true to null, PreBolusRecord.mark(day, listOf(start), zone).timeline.boluses.first().let { it.preBolus to it.minutes })
    }
}
