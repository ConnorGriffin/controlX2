package com.harmonichq.glucose

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import com.harmonichq.glucose.share.LoginStore
import com.harmonichq.glucose.share.ShareClient
import com.harmonichq.glucose.share.ShareFeed
import com.harmonichq.glucose.share.ShareServer
import timber.log.Timber
import java.io.File
import java.util.concurrent.Executors

/**
 * The phone's one glucose feed. Call [start] from a running foreground
 * service: the service keeps the process and its network alive while the
 * screen is off, and a wake-up alarm asks Share just after each reading is due.
 */
object Glucose {
    @Volatile private var feed: ShareFeed? = null
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "harmonic-glucose") }

    /**
     * A test build may point the feed at a fake server. It is read once, when the
     * feed is first made, and is never set in the app Connor uses.
     */
    @Volatile var serverOverrideForTesting: String? = null

    /** The current reading, the ones before it, and the feed's state. */
    fun feed(context: Context): ShareFeed =
        feed ?: synchronized(this) {
            feed ?: make(context.applicationContext).also { feed = it }
        }

    private fun make(app: Context) = ShareFeed(
        store = ReadingStore(app),
        logins = LoginStore(File(app.noBackupFilesDir, LoginStore.FILE_NAME), LoginStore::keystoreKey),
        client = ShareClient(serverOverrideForTesting),
    )

    /**
     * Starts asking Share for readings, if signed in. Safe to call more than
     * once: right after an ask, it only sets the alarm for the next one.
     */
    fun start(context: Context) = ask(context.applicationContext, skipIfRecent = true)

    /** Signs in off the main thread, then keeps asking. [done] runs on the worker thread. */
    fun signIn(context: Context, server: ShareServer, username: String, password: String, done: (FeedState) -> Unit = {}) {
        val app = context.applicationContext
        worker.execute {
            val state = feed(app).signIn(server, username, password)
            reschedule(app, feed(app).nextAskMs)
            done(state)
        }
    }

    fun signOut(context: Context) {
        val app = context.applicationContext
        worker.execute {
            cancel(app)
            feed(app).signOut()
        }
    }

    internal fun pollNow(app: Context) = ask(app, skipIfRecent = false)

    private fun ask(app: Context, skipIfRecent: Boolean) {
        val wakeLock = app.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "harmonic:glucose")
            .apply { acquire(WAKE_LOCK_TIMEOUT_MS) }
        worker.execute {
            try {
                val feed = feed(app)
                val recent = System.currentTimeMillis() - feed.lastAskAtMs < RECENT_ASK_MS
                reschedule(app, if (skipIfRecent && recent) feed.nextAskMs else feed.poll())
            } catch (e: Exception) {
                Timber.e(e, "Glucose poll failed")
                reschedule(app, ShareFeed.SLOWEST_MS)
            } finally {
                if (wakeLock.isHeld) wakeLock.release()
            }
        }
    }

    /** Whether exact wake-up alarms are allowed; without them Android may delay asks by many minutes. */
    fun exactAlarmsAllowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    private fun reschedule(app: Context, delayMs: Long?) {
        if (delayMs == null) return cancel(app)
        val alarms = app.getSystemService(AlarmManager::class.java)
        val at = SystemClock.elapsedRealtime() + delayMs
        if (exactAlarmsAllowed(app)) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pending(app))
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pending(app))
        }
        Timber.d("Next glucose ask in %d s, state %s", delayMs / 1000, feed(app).state.value)
    }

    private fun cancel(app: Context) {
        app.getSystemService(AlarmManager::class.java).cancel(pending(app))
    }

    private fun pending(app: Context): PendingIntent = PendingIntent.getBroadcast(
        app, 0, Intent(app, PollReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private const val WAKE_LOCK_TIMEOUT_MS = 2 * 60_000L
    private const val RECENT_ASK_MS = 60_000L
}

/** The wake-up alarm: asks Share now. */
class PollReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Glucose.pollNow(context.applicationContext)
}
