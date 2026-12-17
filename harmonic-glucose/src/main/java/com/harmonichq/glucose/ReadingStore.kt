package com.harmonichq.glucose

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs

/**
 * Glucose readings kept on the phone, one row per Dexcom reading.
 *
 * Dexcom takes a reading every five minutes, and its app may post the same
 * notification again in between. Readings arrive in time order, and [add]
 * compares each with the newest one stored:
 * - closer than [MIN_SPACING_MS] with the same value: a repeat, dropped;
 * - closer than [MIN_SPACING_MS] with a different value: the newer notification
 *   wins and replaces the stored reading;
 * - older than the newest stored reading: dropped;
 * - otherwise a new reading.
 */
class ReadingStore(context: Context, name: String? = DB_NAME) : GlucoseFeed {
    private val db = Helper(context, name).writableDatabase

    private val latestFlow = MutableStateFlow(queryLatest())
    override val changes: StateFlow<GlucoseReading?> = latestFlow

    /**
     * Stores [reading] unless it repeats the newest one held. When its trend is
     * unknown, the trend is worked out from the reading up to
     * [TREND_LOOKBACK_MS] before it. Returns the stored reading, or null for a
     * repeat.
     */
    @Synchronized
    fun add(reading: GlucoseReading): GlucoseReading? {
        val newest = latestFlow.value
        if (newest != null) {
            if (reading.timeMs <= newest.timeMs) return null
            if (reading.timeMs - newest.timeMs < MIN_SPACING_MS) {
                if (reading.mgdl == newest.mgdl && reading.bound == newest.bound) return null
                db.delete(TABLE, "time_ms = ?", arrayOf(newest.timeMs.toString()))
            }
        }

        val stored = if (reading.trend != null) reading else reading.copy(trend = trendFromPrevious(reading))
        db.insert(TABLE, null, ContentValues().apply {
            put("time_ms", stored.timeMs)
            put("mgdl", stored.mgdl)
            put("trend", stored.trend?.name)
            put("bound", stored.bound.name)
            put("source", stored.source.name)
        })
        latestFlow.value = stored
        return stored
    }

    override fun latest(): GlucoseReading? = latestFlow.value

    override fun since(sinceMs: Long): List<GlucoseReading> = readingsBetween(sinceMs, Long.MAX_VALUE)

    /** The time of the first reading ever stored, or null. */
    fun firstTimeMs(): Long? =
        db.rawQuery("SELECT MIN(time_ms) FROM $TABLE", null).use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
        }

    private fun trendFromPrevious(reading: GlucoseReading): Trend? {
        if (reading.bound != Bound.NONE) return null
        val previous = readingsBetween(reading.timeMs - TREND_LOOKBACK_MS, reading.timeMs - 1).lastOrNull()
            ?: return null
        if (previous.bound != Bound.NONE) return null
        val minutes = (reading.timeMs - previous.timeMs) / 60_000.0
        return Trends.fromRate((reading.mgdl - previous.mgdl) / minutes)
    }

    private fun queryLatest(): GlucoseReading? =
        db.query(TABLE, null, null, null, null, null, "time_ms DESC", "1").use { c ->
            if (c.moveToFirst()) c.toReading() else null
        }

    private fun readingsBetween(fromMs: Long, toMs: Long): List<GlucoseReading> =
        db.query(
            TABLE, null, "time_ms >= ? AND time_ms <= ?",
            arrayOf(fromMs.toString(), toMs.toString()), null, null, "time_ms ASC",
        ).use { c ->
            buildList { while (c.moveToNext()) add(c.toReading()) }
        }

    private fun android.database.Cursor.toReading() = GlucoseReading(
        timeMs = getLong(getColumnIndexOrThrow("time_ms")),
        mgdl = getInt(getColumnIndexOrThrow("mgdl")),
        trend = getString(getColumnIndexOrThrow("trend"))?.let { Trend.valueOf(it) },
        bound = Bound.valueOf(getString(getColumnIndexOrThrow("bound"))),
        source = Source.valueOf(getString(getColumnIndexOrThrow("source"))),
    )

    private class Helper(context: Context, name: String?) : SQLiteOpenHelper(context, name, null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE $TABLE (time_ms INTEGER PRIMARY KEY, mgdl INTEGER NOT NULL, " +
                    "trend TEXT, bound TEXT NOT NULL, source TEXT NOT NULL)"
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    companion object {
        const val DB_NAME = "harmonic-glucose.db"
        const val TABLE = "readings"

        /** Dexcom's readings are five minutes apart; two closer than this are one reading. */
        const val MIN_SPACING_MS = 4 * 60_000L

        /** How far back a reading may be to work out the trend from it. */
        const val TREND_LOOKBACK_MS = 11 * 60_000L
    }
}

internal object Trends {
    /**
     * Dexcom's arrows by rate of change in mg/dL per minute: flat within 1,
     * 45 degrees from 1 to 2, single from 2 to 3, double past 3.
     */
    fun fromRate(mgdlPerMinute: Double): Trend {
        val r = abs(mgdlPerMinute)
        val up = mgdlPerMinute > 0
        return when {
            r < 1.0 -> Trend.FLAT
            r < 2.0 -> if (up) Trend.FORTY_FIVE_UP else Trend.FORTY_FIVE_DOWN
            r < 3.0 -> if (up) Trend.SINGLE_UP else Trend.SINGLE_DOWN
            else -> if (up) Trend.DOUBLE_UP else Trend.DOUBLE_DOWN
        }
    }
}
