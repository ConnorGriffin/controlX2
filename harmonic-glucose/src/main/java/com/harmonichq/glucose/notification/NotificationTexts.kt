package com.harmonichq.glucose.notification

import android.app.Notification
import android.content.Context
import android.os.Bundle
import android.service.notification.StatusBarNotification
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.RemoteViews
import timber.log.Timber

/** One piece of a notification's visible content, and where it was found. */
data class NotificationPart(
    /** `extra:android.title`, or `view:<layout>/<id>:<class>` for a view in a custom layout. */
    val where: String,
    val text: String,
)

/** What the parser needs from a posted notification, with no Android types in it. */
data class NotificationSnapshot(
    val packageName: String,
    val postTimeMs: Long,
    val whenMs: Long,
    val ongoing: Boolean,
    val parts: List<NotificationPart>,
)

/**
 * Turns a posted notification into a [NotificationSnapshot]: the text extras,
 * and the text and content descriptions of every view in its custom layouts.
 * Dexcom's ongoing notification draws its reading in a custom layout, so the
 * extras alone may hold none of it.
 */
internal object NotificationTexts {
    /** Marks a layout that could not be drawn; the text is the exception. */
    const val INFLATE_FAILED = "failed:"

    private val TEXT_EXTRAS = listOf(
        Notification.EXTRA_TITLE,
        Notification.EXTRA_TITLE_BIG,
        Notification.EXTRA_TEXT,
        Notification.EXTRA_BIG_TEXT,
        Notification.EXTRA_SUB_TEXT,
        Notification.EXTRA_INFO_TEXT,
        Notification.EXTRA_SUMMARY_TEXT,
    )

    fun snapshot(context: Context, sbn: StatusBarNotification): NotificationSnapshot {
        val n = sbn.notification
        val parts = mutableListOf<NotificationPart>()
        parts += extrasParts(n.extras)
        n.tickerText?.let { parts += NotificationPart("ticker", it.toString()) }
        @Suppress("DEPRECATION")
        listOf("content" to n.contentView, "big" to n.bigContentView, "headsUp" to n.headsUpContentView)
            .forEach { (name, views) -> if (views != null) parts += viewParts(posterContext(context, sbn), name, views) }
        return NotificationSnapshot(
            packageName = sbn.packageName,
            postTimeMs = sbn.postTime,
            whenMs = n.`when`,
            ongoing = sbn.isOngoing,
            parts = parts.filter { it.text.isNotBlank() },
        )
    }

    /**
     * The posting app's context, so its layout finds its own resources. A
     * notification read from the active list when the listener connects
     * otherwise fails with "Resource ID ... is not valid" (seen on API 37).
     */
    private fun posterContext(context: Context, sbn: StatusBarNotification): Context =
        try {
            context.createPackageContext(sbn.packageName, 0)
        } catch (e: Exception) {
            context
        }

    private fun extrasParts(extras: Bundle?): List<NotificationPart> {
        if (extras == null) return emptyList()
        val parts = TEXT_EXTRAS.mapNotNull { key ->
            extras.getCharSequence(key)?.let { NotificationPart("extra:$key", it.toString()) }
        }
        val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.mapIndexed { i, line -> NotificationPart("extra:${Notification.EXTRA_TEXT_LINES}[$i]", line.toString()) }
            .orEmpty()
        return parts + lines
    }

    private fun viewParts(context: Context, name: String, views: RemoteViews): List<NotificationPart> {
        val root = try {
            views.apply(context, FrameLayout(context))
        } catch (e: Exception) {
            Timber.w(e, "Could not inflate the %s layout of a %s notification", name, views.`package`)
            return listOf(NotificationPart("$INFLATE_FAILED$name", "${e.javaClass.simpleName}: ${e.message}"))
        }
        val out = mutableListOf<NotificationPart>()
        walk(root) { v ->
            val id = idName(v)
            val where = "view:$name/$id:${v.javaClass.simpleName}"
            if (v is TextView && !v.text.isNullOrBlank()) out += NotificationPart(where, v.text.toString())
            if (v.contentDescription?.isNotBlank() == true) out += NotificationPart("$where#desc", v.contentDescription.toString())
        }
        return out
    }

    /** Visits [v] and its descendants, skipping anything not drawn. */
    fun walk(v: View, visit: (View) -> Unit) {
        if (v.visibility != View.VISIBLE) return
        visit(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i), visit)
    }

    fun idName(v: View): String =
        if (v.id == View.NO_ID) "-" else try {
            v.resources.getResourceEntryName(v.id)
        } catch (e: Exception) {
            "0x" + Integer.toHexString(v.id)
        }
}
