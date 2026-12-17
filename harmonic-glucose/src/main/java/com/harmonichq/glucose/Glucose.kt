package com.harmonichq.glucose

import android.content.Context
import com.harmonichq.glucose.notification.DexcomNotificationParser
import com.harmonichq.glucose.notification.LayoutRecorder
import com.harmonichq.glucose.notification.NotificationSnapshot
import com.harmonichq.glucose.notification.Parsed
import timber.log.Timber

/** The phone's one glucose feed, and what feeds it. */
object Glucose {
    @Volatile private var store: ReadingStore? = null

    /** The current reading and the ones before it. */
    fun feed(context: Context): GlucoseFeed = store(context)

    internal fun store(context: Context): ReadingStore =
        store ?: synchronized(this) {
            store ?: ReadingStore(context.applicationContext).also { store = it }
        }

    /**
     * Handles a posted notification: stores its reading if it is Dexcom's
     * glucose notification, and records its layout if it cannot be read and
     * recording is on. Returns what the notification said.
     */
    internal fun ingest(context: Context, snapshot: NotificationSnapshot): Parsed {
        val parsed = DexcomNotificationParser.parse(snapshot)
        if (parsed == Parsed.NotGlucose) return parsed
        val status = ListenerStatus(context)
        status.dexcomSeen(snapshot.postTimeMs, parsed)
        when (parsed) {
            is Parsed.Reading -> {
                val stored = store(context).add(
                    GlucoseReading(timeMs = snapshot.postTimeMs, mgdl = parsed.mgdl, trend = null, bound = parsed.bound)
                )
                Timber.d("Dexcom notification: %s", if (stored == null) "repeat" else "new reading")
            }
            is Parsed.Unreadable -> {
                Timber.w("Dexcom notification unreadable: %s", parsed.why)
                if (status.recordUnreadable) LayoutRecorder(context).record(snapshot, parsed.why)
            }
            else -> Unit
        }
        return parsed
    }
}
