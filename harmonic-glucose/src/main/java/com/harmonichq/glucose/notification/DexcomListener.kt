package com.harmonichq.glucose.notification

import android.content.ComponentName
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.harmonichq.glucose.Glucose
import com.harmonichq.glucose.ListenerStatus
import timber.log.Timber

/** Reads the Dexcom app's notifications once the user grants notification access. */
class DexcomListener : NotificationListenerService() {

    override fun onListenerConnected() {
        instance = this
        ListenerStatus(this).connected(System.currentTimeMillis())
        Timber.i("Notification listener connected")
        activeDexcom().forEach { ingest(it) }
    }

    override fun onListenerDisconnected() {
        instance = null
        ListenerStatus(this).disconnected(System.currentTimeMillis())
        Timber.w("Notification listener disconnected; asking to rebind")
        requestRebind(ComponentName(this, DexcomListener::class.java))
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (DexcomNotificationParser.isDexcom(sbn.packageName)) ingest(sbn)
    }

    private fun ingest(sbn: StatusBarNotification) {
        try {
            Glucose.ingest(this, NotificationTexts.snapshot(this, sbn))
        } catch (e: Exception) {
            Timber.e(e, "Could not handle a Dexcom notification")
        }
    }

    private fun activeDexcom(): List<StatusBarNotification> =
        try {
            activeNotifications.orEmpty().filter { DexcomNotificationParser.isDexcom(it.packageName) }
        } catch (e: SecurityException) {
            emptyList()
        }

    /** Records the layout of every Dexcom notification showing now. Returns how many. */
    internal fun recordShowing(): Int {
        val recorder = LayoutRecorder(this)
        val showing = activeDexcom()
        showing.forEach { sbn ->
            val snapshot = NotificationTexts.snapshot(this, sbn)
            recorder.record(snapshot, "recorded by hand: ${DexcomNotificationParser.parse(snapshot)}")
        }
        return showing.size
    }

    companion object {
        /** The connected listener, or null when notification access is off or not yet bound. */
        @Volatile internal var instance: DexcomListener? = null
    }
}
