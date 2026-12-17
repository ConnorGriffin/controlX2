package com.harmonichq.android

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDatabase
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.gson.JsonObject
import com.harmonichq.bolus.Answer
import com.harmonichq.bolus.HarmonicBolus
import com.harmonichq.bolus.ControlX2PumpLink as BolusPump
import com.harmonichq.bolus.Outcome
import com.harmonichq.data.HarmonicData
import com.harmonichq.glucose.Glucose as Feed
import com.harmonichq.oref.Bolus
import com.harmonichq.oref.Change
import com.harmonichq.oref.Glucose
import com.harmonichq.oref.Live
import com.harmonichq.oref.Moment
import com.harmonichq.oref.Oref0
import com.harmonichq.oref.Oref0History
import com.harmonichq.oref.Oref0Settings
import com.harmonichq.oref.Suggestions
import com.harmonichq.ui.now.Suggestion
import com.harmonichq.ui.settings.SuggestionSettings
import com.harmonichq.ui.settings.SuggestionsLink
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.controlx2.shared.util.pumpTimeToLocalTz
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.builders.ControlIQInfoRequestBuilder
import com.jwoglom.pumpx2.pump.messages.builders.LastBolusStatusRequestBuilder
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQInfoAbstractResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/**
 * Suggested boluses on the phone, for as long as CommService runs: CommService starts it, hands it
 * every pump message, and stops it. At each new Dexcom reading it asks the pump whether Control-IQ's
 * Sleep is on and for its last bolus, then asks oref0 ([Suggestions] decides what that does). The
 * live suggestion shows on Now ([shown]) and in a notification that alerts once when it starts,
 * updates silently, and goes when it ends or is dismissed. Every run is kept in
 * `files/harmonic-suggestions/runs.jsonl`.
 *
 * It never doses by itself: Deliver, on Now or the notification, sends one bolus through
 * Harmonic's bolus layer, only while that amount is still the live one.
 */
object HarmonicSuggestions {
    /** The live suggestion as Now shows it: null with none, or a dismissed one. Read on the main thread. */
    var shown by mutableStateOf<Suggestion?>(null)
        private set

    private val lock = Mutex()
    private var scope: CoroutineScope? = null
    private var oref0: Oref0? = null
    private val suggestions = Suggestions(ask = { inputs -> oref0().suggest(inputs) })

    /** The last Sleep answer from the pump, and when it came. */
    @Volatile private var sleep: Pair<Boolean, Long>? = null
    /** The pump's last bolus, which the store's history may not have yet. */
    @Volatile private var lastBolus: Bolus? = null

    /** Starts it. Call it on the main thread. Nothing it does can stop the pump service starting. */
    fun start(context: Context) = try {
        stop()
        val app = context.applicationContext
        channel(app)
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { scope = it }
        val feed = Feed.feed(app)
        s.launch {
            var lastMs = 0L
            feed.changes.collect { reading ->
                if (reading == null || reading.timeMs <= lastMs) return@collect
                lastMs = reading.timeMs
                runCatching { onReading(app) }.onFailure { Timber.e(it, "HarmonicSuggestions: a reading was not worked out") }
            }
        }
    } catch (e: Exception) {
        Timber.e(e, "HarmonicSuggestions: not started")
    }

    /** Every pump message, on the pump thread. */
    fun onPumpMessage(message: Message) {
        when (message) {
            is ControlIQInfoAbstractResponse ->
                sleep = (message.currentUserModeType == ControlIQInfoAbstractResponse.UserModeType.SLEEP) to System.currentTimeMillis()
            is LastBolusStatusAbstractResponse -> if (message.timestamp > 0 && message.deliveredVolume > 0) {
                lastBolus = Bolus(pumpTimeToLocalTz(message.timestampInstant), message.deliveredVolume / 1000.0)
            }
        }
    }

    /** Stops it, ending any live suggestion without a record of it lapsing. Call it on the main thread. */
    fun stop() {
        scope?.let { (it.coroutineContext[Job])?.cancel() }
        scope = null
        shown = null
    }

    /** Settings' link: the switch and its two values, kept in the app's preferences. */
    fun settings(context: Context): SuggestionsLink = Settings.of(context.applicationContext)

    /**
     * Deliver, from Now or the notification ([from]): one bolus of [suggestion]'s units, only if it
     * is still the live amount and a bolus may be sent now. Null, with nothing sent, otherwise.
     */
    suspend fun deliver(context: Context, suggestion: Suggestion, from: String): Answer? {
        val app = context.applicationContext
        val requests = HarmonicBolus.requests(app) ?: return null
        if (!Prefs(app).insulinDeliveryActions() || !BolusPump.connected || busy(app)) return null
        val live = lock.withLock { suggestions.take(suggestion.id) } ?: return null
        withContext(Dispatchers.Main) { show(app, null) }
        val id = UUID.randomUUID().toString()
        val answer = withContext(Dispatchers.IO) { requests.bolus(id, System.currentTimeMillis() / 1000, live.hundredths, 0) }
        record(app, "delivered", live) { addProperty("from", from); addProperty("outcome", answer.outcome.wire); addProperty("bolusId", answer.id) }
        return answer
    }

    /** Dismiss, from Now or the notification: hides the run until oref0 stops suggesting. */
    suspend fun dismiss(context: Context, id: String) {
        val app = context.applicationContext
        val live = lock.withLock { if (suggestions.dismiss(id)) suggestions.live else null } ?: return
        withContext(Dispatchers.Main) { show(app, null) }
        record(app, "dismissed", live)
    }

    private suspend fun onReading(app: Context) {
        val settings = Settings.of(app).settings
        if (settings.on) askPump(app)
        val now = Instant.now()
        val moment = Moment(
            now = now,
            on = settings.on,
            sleep = sleep?.takeIf { now.toEpochMilli() - it.second <= SLEEP_GOOD_FOR_MS }?.first ?: true,
            pumpConnected = BolusPump.connected,
            bolusBusy = busy(app),
            inputs = if (settings.on) withContext(Dispatchers.IO) { inputs(app, now, settings) } else null,
        )
        val change = lock.withLock { withContext(Dispatchers.Default) { suggestions.at(moment) } }
        when (change) {
            is Change.Started -> { record(app, "offered", change.live); show(app, change.live, alert = true) }
            is Change.Updated -> { record(app, "offered", change.live); show(app, change.live, alert = false) }
            is Change.Ended -> { record(app, "lapsed", change.live); show(app, null) }
            Change.Nothing -> {}
        }
    }

    /** Asks the pump for Control-IQ's mode and its last bolus, and gives it a few seconds to answer. */
    private suspend fun askPump(app: Context) {
        if (!BolusPump.connected) return
        val api = BolusPump.apiVersion
        pumpCommands(app)(SendType.BUST_CACHE, listOf(ControlIQInfoRequestBuilder.create(api), LastBolusStatusRequestBuilder.create(api)))
        val asked = System.currentTimeMillis()
        repeat(10) {
            if ((sleep?.second ?: 0) >= asked) return
            delay(500)
        }
    }

    /** oref0's inputs from the engine's store and Dexcom's readings, with the pump's last bolus if the store lacks it. */
    private fun inputs(app: Context, now: Instant, s: SuggestionSettings) = runCatching {
        val file = HarmonicData.storeFile(app)
        if (!file.exists()) return@runCatching null
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            val store = Oref0History.Store { sql, args ->
                db.rawQuery(sql, args.toTypedArray()).use { c ->
                    buildList {
                        while (c.moveToNext()) add((0 until c.columnCount).map { i ->
                            when (c.getType(i)) {
                                android.database.Cursor.FIELD_TYPE_NULL -> null
                                android.database.Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                                android.database.Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i)
                                else -> c.getString(i)
                            }
                        })
                    }
                }
            }
            val dexcom = Feed.feed(app).since(now.toEpochMilli() - Oref0History.LOOKBACK.toMillis())
                .mapNotNull { r -> r.mgdl?.let { Glucose(Instant.ofEpochMilli(r.timeMs), it.toDouble()) } }
            val history = Oref0History.read(store, ZoneId.of(HarmonicData.pumpZone()), now, now)
            val inputs = history.inputsAt(now, Oref0Settings(0.0, 0.0), dexcom) ?: return@runCatching null
            val maxBasal = MAX_BASAL_TIMES * (inputs.profile.segments.maxOfOrNull { it.basalRate } ?: 0.0)
            val prefs = Oref0Settings.ADVISOR + mapOf("maxSMBBasalMinutes" to s.largestMinutes, "maxUAMSMBBasalMinutes" to s.largestMinutes)
            val pumpBolus = lastBolus?.takeIf { b -> b.time <= now && inputs.boluses.none { Math.abs(it.time.epochSecond - b.time.epochSecond) <= 120 } }
            inputs.copy(
                boluses = (inputs.boluses + listOfNotNull(pumpBolus)).sortedBy { it.time },
                settings = Oref0Settings(s.maxOnBoardHundredths / 100.0, maxBasal, prefs),
            )
        }
    }.onFailure { Timber.e(it, "HarmonicSuggestions: the store could not be read") }.getOrNull()

    /** A bolus is running, being sent or canceled, or has no answer. */
    private fun busy(app: Context): Boolean {
        val b = HarmonicBolus.requests(app)?.current() ?: return false
        return b.running || b.outcome in setOf(Outcome.SENDING, Outcome.NO_ANSWER, Outcome.CANCELING, Outcome.CANCEL_NO_ANSWER)
    }

    private suspend fun oref0(): Oref0 = oref0 ?: Oref0.start().also { oref0 = it }

    /** Shows [live] on Now and in the notification, or takes both away; a dismissed one shows nowhere. */
    private fun show(app: Context, live: Live?, alert: Boolean = false) {
        val s = live?.takeIf { !it.dismissed }?.let { Suggestion(it.id, it.hundredths, it.headingTo, it.stillNeeded, it.forecast) }
        shown = s
        val nm = NotificationManagerCompat.from(app)
        if (s == null) return nm.cancel(NOTIFICATION_ID)
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val amount = "${units(s.hundredths)} U"
        val detail = listOfNotNull(s.headingTo?.let { "Heading to $it" }, s.stillNeeded?.let { "Still needed ${units(it)} U" }).joinToString(" · ")
        val n = NotificationCompat.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.bolus_icon)
            .setContentTitle("Suggested $amount")
            .setContentText(detail)
            .setOnlyAlertOnce(!alert)
            .setSilent(!alert)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(false)
            .setContentIntent(PendingIntent.getActivity(app, 0, app.packageManager.getLaunchIntentForPackage(app.packageName), PendingIntent.FLAG_IMMUTABLE))
            .addAction(0, "Deliver", action(app, Actions.DELIVER, s))
            .addAction(0, "Dismiss", action(app, Actions.DISMISS, s))
            .build()
        nm.notify(NOTIFICATION_ID, n)
    }

    private fun action(app: Context, what: String, s: Suggestion) = PendingIntent.getBroadcast(
        app, what.hashCode(),
        Intent(app, Actions::class.java).setAction(what).putExtra(Actions.ID, s.id).putExtra(Actions.HUNDREDTHS, s.hundredths),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun channel(app: Context) {
        val c = NotificationChannel(CHANNEL, "Suggested boluses", NotificationManager.IMPORTANCE_HIGH)
        app.getSystemService(NotificationManager::class.java).createNotificationChannel(c)
    }

    /** One line of the run's record: what happened, the amount, and oref0's answer at that moment. */
    private fun record(app: Context, kind: String, live: Live, more: JsonObject.() -> Unit = {}) = runCatching {
        val a = live.answer
        val o = JsonObject().apply {
            addProperty("t", System.currentTimeMillis())
            addProperty("run", live.runId)
            addProperty("id", live.id)
            addProperty("kind", kind)
            addProperty("hundredths", live.hundredths)
            a.bg?.let { addProperty("bg", it) }
            a.iob?.let { addProperty("iob", it) }
            a.cob?.let { addProperty("cob", it) }
            a.eventualBg?.let { addProperty("eventualBg", it) }
            a.insulinReq?.let { addProperty("insulinReq", it) }
            addProperty("reason", a.reason)
            more()
        }
        val f = File(app.filesDir, "harmonic-suggestions/runs.jsonl")
        f.parentFile?.mkdirs()
        f.appendText(o.toString() + "\n")
    }.onFailure { Timber.e(it, "HarmonicSuggestions: not recorded") }

    /** The notification's Deliver and Dismiss. */
    class Actions : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val id = intent.getStringExtra(ID) ?: return
            val s = Suggestion(id, intent.getIntExtra(HUNDREDTHS, 0), null, null)
            val pending = goAsync()
            CoroutineScope(Dispatchers.Main).launch {
                try {
                    when (intent.action) {
                        DELIVER -> deliver(context, s, from = "notification")
                        DISMISS -> dismiss(context, id)
                    }
                } finally {
                    pending.finish()
                }
            }
        }

        companion object {
            const val DELIVER = "com.harmonichq.android.suggestion.DELIVER"
            const val DISMISS = "com.harmonichq.android.suggestion.DISMISS"
            const val ID = "id"
            const val HUNDREDTHS = "hundredths"
        }
    }

    /** The switch and its values, in the app's preferences. Off until he turns it on. */
    private class Settings(private val app: Context) : SuggestionsLink {
        private val prefs = app.getSharedPreferences("harmonic-suggestions", Context.MODE_PRIVATE)
        override var settings by mutableStateOf(
            SuggestionSettings(
                on = prefs.getBoolean("on", false),
                maxOnBoardHundredths = prefs.getInt("maxOnBoardHundredths", 1_000),
                largestMinutes = prefs.getInt("largestMinutes", 30),
            ),
        )
            private set

        override fun turn(on: Boolean) {
            prefs.edit().putBoolean("on", on).apply()
            settings = settings.copy(on = on)
            if (!on) scope?.launch { lock.withLock { suggestions.at(Moment(Instant.now(), false, false, false, false, null)) }.also { if (it is Change.Ended) { record(app, "lapsed", it.live); show(app, null) } } }
        }

        companion object {
            private var instance: Settings? = null
            fun of(app: Context) = instance ?: Settings(app).also { instance = it }
        }
    }

    /** Hundredths of a unit: 30 is "0.30". */
    private fun units(h: Int) = java.math.BigDecimal(h).movePointLeft(2).setScale(2).toPlainString()

    private const val CHANNEL = "harmonic-suggestions"
    private const val NOTIFICATION_ID = 5301
    /** A Sleep answer older than this counts as none: with no answer, nothing is suggested. */
    private const val SLEEP_GOOD_FOR_MS = 15 * 60_000L
    /** oref0's max basal: four times the profile's highest rate, its own usual cap. Its temp basal is never sent. */
    private const val MAX_BASAL_TIMES = 4.0
}
