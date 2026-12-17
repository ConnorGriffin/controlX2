package com.harmonichq.dexcomstandin

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews

/**
 * Posts or updates the stand-in's ongoing glucose notification, then closes.
 *
 * adb -s <emulator> shell am start -n com.harmonichq.dexcomstandin/.PostActivity \
 *     --es value 123 --es unit mg/dL [--es status "5 min ago"] [--ez cancel true]
 */
class PostActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val nm = getSystemService(NotificationManager::class.java)
        if (intent.getBooleanExtra("cancel", false)) {
            nm.cancel(ID)
        } else {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Glucose", NotificationManager.IMPORTANCE_LOW))
            val views = RemoteViews(packageName, R.layout.glucose_notification).apply {
                setTextViewText(R.id.value, intent.getStringExtra("value") ?: "---")
                setTextViewText(R.id.unit, intent.getStringExtra("unit") ?: "")
                intent.getStringExtra("status")?.let {
                    setTextViewText(R.id.status, it)
                    setViewVisibility(R.id.status, View.VISIBLE)
                }
            }
            val n = Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCustomContentView(views)
                .setStyle(Notification.DecoratedCustomViewStyle())
                .build()
            nm.notify(ID, n)
        }
        finish()
    }

    private companion object {
        const val CHANNEL = "glucose"
        const val ID = 1
    }
}
