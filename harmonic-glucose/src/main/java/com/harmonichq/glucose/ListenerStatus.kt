package com.harmonichq.glucose

import android.content.Context
import com.harmonichq.glucose.notification.Parsed

/** What the test screen shows about the notification listener, kept across restarts. */
internal class ListenerStatus(context: Context) {
    private val prefs = context.getSharedPreferences("harmonic-glucose", Context.MODE_PRIVATE)

    val connectedAtMs: Long get() = prefs.getLong(CONNECTED, 0)
    val disconnectedAtMs: Long get() = prefs.getLong(DISCONNECTED, 0)
    val connected: Boolean get() = connectedAtMs > disconnectedAtMs

    val lastDexcomAtMs: Long get() = prefs.getLong(LAST_DEXCOM, 0)
    val lastOutcome: String get() = prefs.getString(LAST_OUTCOME, "") ?: ""
    val unreadableCount: Int get() = prefs.getInt(UNREADABLE, 0)

    var recordUnreadable: Boolean
        get() = prefs.getBoolean(RECORD, false)
        set(value) = prefs.edit().putBoolean(RECORD, value).apply()

    fun connected(nowMs: Long) = prefs.edit().putLong(CONNECTED, nowMs).apply()
    fun disconnected(nowMs: Long) = prefs.edit().putLong(DISCONNECTED, nowMs).apply()

    fun dexcomSeen(atMs: Long, parsed: Parsed) {
        val outcome = when (parsed) {
            is Parsed.Reading -> "reading"
            Parsed.NoReading -> "no reading"
            is Parsed.Unreadable -> "unreadable: ${parsed.why}"
            Parsed.NotGlucose -> "not glucose"
        }
        prefs.edit()
            .putLong(LAST_DEXCOM, atMs)
            .putString(LAST_OUTCOME, outcome)
            .putInt(UNREADABLE, unreadableCount + if (parsed is Parsed.Unreadable) 1 else 0)
            .apply()
    }

    private companion object {
        const val CONNECTED = "listener_connected_at"
        const val DISCONNECTED = "listener_disconnected_at"
        const val LAST_DEXCOM = "last_dexcom_at"
        const val LAST_OUTCOME = "last_outcome"
        const val UNREADABLE = "unreadable_count"
        const val RECORD = "record_unreadable"
    }
}
