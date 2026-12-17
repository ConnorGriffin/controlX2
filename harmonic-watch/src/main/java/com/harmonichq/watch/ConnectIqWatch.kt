package com.harmonichq.watch

import android.content.Context
import com.garmin.android.connectiq.ConnectIQ
import com.garmin.android.connectiq.IQApp
import com.garmin.android.connectiq.IQDevice
import com.harmonichq.bolus.BolusQuotes
import com.harmonichq.bolus.BolusRequests
import com.harmonichq.glucose.GlucoseFeed
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * The watch link over Garmin's Connect IQ companion SDK, which talks to the
 * watch app through Garmin Connect on the phone. Start it on the main thread
 * from something that lives as long as the pump connection; [stop] ends it.
 *
 * The phone sends its state when the watch asks (`refresh`), after every
 * answer, when a new reading arrives, every [BOLUS_EVERY_MS] while a Harmonic
 * bolus is in progress (and once more after, so the watch sees it end), and
 * every [STATE_EVERY_MS] otherwise; but only within [AWAKE_MS] of the watch's
 * last message, so a watch app that is closed is not sent anything.
 */
class ConnectIqWatch(
    private val context: Context,
    requests: () -> BolusRequests?,
    quotes: BolusQuotes,
    private val glucose: GlucoseFeed,
    private val pump: WatchPump,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val app = IQApp(WatchLink.APP_ID)
    private val ciq: ConnectIQ = ConnectIQ.getInstance(context, ConnectIQ.IQConnectType.WIRELESS)
    @Volatile private var ready = false
    private val link = WatchLink(::send, requests, quotes, glucose, pump)

    @Volatile private var heardMs = Long.MIN_VALUE / 2
    @Volatile private var stateMs = 0L

    fun start() {
        ciq.initialize(context, false, object : ConnectIQ.ConnectIQListener {
            override fun onSdkReady() {
                ready = true
                Timber.i("ConnectIqWatch: ready")
                listen()
            }

            override fun onInitializeError(status: ConnectIQ.IQSdkErrorStatus?) {
                Timber.w("ConnectIqWatch: Garmin Connect is not available: $status")
            }

            override fun onSdkShutDown() {
                ready = false
            }
        })
        scope.launch {
            var inProgress = false
            while (true) {
                delay(BOLUS_EVERY_MS)
                if (!awake()) continue
                val now = link.bolusInProgress()
                if (now || inProgress || System.currentTimeMillis() - stateMs >= STATE_EVERY_MS) {
                    if (!now) pump.ask()
                    sendState()
                }
                inProgress = now
            }
        }
        scope.launch {
            glucose.changes.collect { if (awake()) sendState() }
        }
    }

    fun stop() {
        scope.cancel()
        if (ready) runCatching { ciq.shutdown(context) }.onFailure { Timber.w(it, "ConnectIqWatch: shutdown") }
        ready = false
    }

    /** Listens to the watch app on every watch Garmin Connect knows. */
    private fun listen() = runCatching {
        for (device in ciq.knownDevices.orEmpty()) {
            ciq.registerForAppEvents(device, app) { _, _, messages, status ->
                if (status != ConnectIQ.IQMessageStatus.SUCCESS) return@registerForAppEvents
                heardMs = System.currentTimeMillis()
                for (m in messages.orEmpty()) scope.launch { link.handle(m) }
            }
        }
    }.onFailure { Timber.w(it, "ConnectIqWatch: could not listen") }

    private fun awake() = System.currentTimeMillis() - heardMs < AWAKE_MS

    private suspend fun sendState() {
        stateMs = System.currentTimeMillis()
        runCatching { link.sendState() }.onFailure { Timber.w(it, "ConnectIqWatch: no state") }
    }

    /** Sends [message] to the watch app on every connected watch. */
    private fun send(message: Map<String, Any>) {
        if (!ready) return
        runCatching {
            for (device in ciq.knownDevices.orEmpty()) {
                if (ciq.getDeviceStatus(device) != IQDevice.IQDeviceStatus.CONNECTED) continue
                ciq.sendMessage(device, app, message) { _, _, status ->
                    if (status != ConnectIQ.IQMessageStatus.SUCCESS) Timber.w("ConnectIqWatch: ${message["type"]} ${message["id"] ?: ""} not delivered: $status")
                }
            }
        }.onFailure { Timber.w(it, "ConnectIqWatch: could not send ${message["type"]}") }
    }

    companion object {
        /** How long after the watch's last message the phone keeps sending it the state. */
        const val AWAKE_MS = 15 * 60_000L
        const val BOLUS_EVERY_MS = 10_000L
        const val STATE_EVERY_MS = 60_000L
    }
}
