package com.harmonichq.oref

import com.google.gson.JsonParser
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Harmonic's history as oref0 reads it: glucose, boluses, Control-IQ's basal, carbs and
 * the pump's profile, read once from the engine's store ([read]) and asked for oref0's
 * inputs at any moment inside it ([inputsAt]). docs/oref0.md names each mapping.
 */
class Oref0History private constructor(
    private val glucose: List<Glucose>,
    private val boluses: List<Bolus>,
    private val basal: List<BasalDelivery>,
    private val carbs: List<Carbs>,
    private val profiles: List<Pair<Instant, PumpProfile>>,
) {
    /** Rows of one SQL query against the store, each a list of its columns' values. */
    fun interface Store {
        fun rows(sql: String, args: List<String>): List<List<Any?>>
    }

    /**
     * oref0's inputs at [now], from the [LOOKBACK] before it, with [dexcom] (Dexcom
     * Share's readings, which arrive before the pump's) merged into the store's glucose.
     * Null when no pump profile was captured at or before [now]: oref0 needs one.
     */
    fun inputsAt(now: Instant, settings: Oref0Settings, dexcom: List<Glucose> = emptyList()): Oref0Inputs? {
        val profile = profiles.lastOrNull { it.first <= now }?.second ?: return null
        val from = now - LOOKBACK
        fun Instant.inWindow() = this > from && this <= now
        return Oref0Inputs(
            now = now,
            glucose = sameReadingOnce((glucose.window(from, now) { it.time } + dexcom.filter { it.time.inWindow() })),
            boluses = boluses.window(from, now) { it.time },
            basal = basal.window(from, now) { it.start },
            carbs = carbs.window(from, now) { it.time },
            profile = profile,
            settings = settings,
        )
    }

    companion object {
        /** How far back oref0 is given history: carbs count for 6 h, each judged with 5 h of insulin before it. */
        val LOOKBACK: Duration = Duration.ofHours(12)

        /** Two readings this close are one reading seen by two sources (the pump's and Dexcom Share's). */
        private val SAME_READING: Duration = Duration.ofSeconds(150)

        private val STORE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

        /**
         * Reads [store] (the engine's `harmonic.sqlite`) from [LOOKBACK] before [from] to
         * [to]. Its times are wall-clock times in [zone], already on the phone's clock: the
         * app stores the pump's times through its clock (#86).
         */
        fun read(store: Store, zone: ZoneId, from: Instant, to: Instant): Oref0History {
            val lo = LocalDateTime.ofInstant(from - LOOKBACK, zone).format(STORE_TIME)
            val hi = LocalDateTime.ofInstant(to, zone).format(STORE_TIME)
            fun time(v: Any?) = LocalDateTime.parse(v as String, STORE_TIME).atZone(zone).toInstant()
            fun num(v: Any?) = (v as Number).toDouble()
            val window = listOf(lo, hi)

            // A reading with no value is a gap: it is not read.
            val glucose = store.rows(
                "select t, bg from cgm_readings where t >= ? and t <= ? and bg is not null order by t", window,
            ).map { Glucose(time(it[0]), num(it[1])) }

            // Every bolus that delivered insulin, Control-IQ's automatic ones included;
            // `insulin` is what was delivered, so a stopped bolus counts what it gave.
            val boluses = store.rows(
                "select t, insulin from bolus_events where t >= ? and t <= ? and insulin > 0 order by t", window,
            ).map { Bolus(time(it[0]), num(it[1])) }

            // Every basal row at the rate the pump ran: Control-IQ's, its suspensions,
            // profile basal and Connor's own temp rates. oref0 counts each against the
            // profile's rate at that time, as a temp basal.
            val basal = store.rows(
                "select t, duration_mins, basal_rate from basal_events " +
                    "where t >= ? and t <= ? and duration_mins > 0 and basal_rate is not null order by t", window,
            ).map { BasalDelivery(time(it[0]), num(it[1]), num(it[2])) }

            // Carbs entered with a bolus that delivered insulin (a cancelled bolus's carbs
            // are entered again with the next one), and carbs logged on the watch or phone.
            val carbs = store.rows(
                "select t, carbs from bolus_events where t >= ? and t <= ? and carbs > 0 and insulin > 0 " +
                    "union all select t, grams from carb_entries where t >= ? and t <= ? and grams > 0 order by 1",
                window + window,
            ).map { Carbs(time(it[0]), num(it[1])) }

            // The active profile as captured over time; a capture holds until the next.
            // The window's captures, and the last one before it.
            val profiles = store.rows(
                "select captured_at, segments_json, dia_min from profile_settings where idp = active_idp " +
                    "and captured_at >= coalesce((select max(captured_at) from profile_settings " +
                    "where idp = active_idp and captured_at <= ?), '') and captured_at <= ? order by captured_at",
                window,
            ).map { row ->
                val segments = JsonParser.parseString(row[1] as String).asJsonArray.map { s ->
                    val a = s.asJsonArray
                    ProfileSegment(a[0].asInt, a[1].asDouble, a[2].asDouble, a[3].asDouble, a[4].asDouble)
                }
                time(row[0]) to PumpProfile(segments, num(row[2]) / 60.0)
            }
            return Oref0History(glucose, boluses, basal, carbs, profiles)
        }

        private fun sameReadingOnce(readings: List<Glucose>): List<Glucose> {
            val kept = ArrayList<Glucose>()
            for (g in readings.sortedBy { it.time }) {
                if (kept.isEmpty() || Duration.between(kept.last().time, g.time) >= SAME_READING) kept += g
            }
            return kept
        }

        /** The rows of a time-sorted list after [from] up to [now], found by binary search. */
        private fun <T> List<T>.window(from: Instant, now: Instant, at: (T) -> Instant): List<T> {
            fun firstAfter(t: Instant): Int {
                var lo = 0
                var hi = size
                while (lo < hi) {
                    val mid = (lo + hi) ushr 1
                    if (at(this[mid]) <= t) lo = mid + 1 else hi = mid
                }
                return lo
            }
            return subList(firstAfter(from), firstAfter(now))
        }
    }
}
