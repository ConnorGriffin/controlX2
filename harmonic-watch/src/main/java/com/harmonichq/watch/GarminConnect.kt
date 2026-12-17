package com.harmonichq.watch

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.garmin.android.connectiq.ConnectIQ
import com.garmin.android.connectiq.IQApp
import com.garmin.android.connectiq.IQDevice
import timber.log.Timber

/**
 * Garmin Connect on the phone, as the watch link reaches the watch app through
 * it. In the app it is Garmin's Connect IQ companion SDK ([SdkGarminConnect]);
 * in the tests a fake.
 */
interface GarminConnect {
    /** Connects to Garmin Connect. Later, [ready] runs once it answers, or [gone] when it cannot or stops. */
    fun start(ready: () -> Unit, gone: (String) -> Unit)

    /** Disconnects; safe to call when not connected. */
    fun stop()

    /** Listens to the watch app on every watch Garmin Connect knows now; [heard] gets each batch of messages. How many watches. */
    fun listen(heard: (List<Any?>) -> Unit): Int

    /** Sends [message] to the watch app on every connected watch; [failed] runs, at most once, if it reached none. */
    fun send(message: Map<String, Any>, failed: () -> Unit)
}

/**
 * Garmin's Connect IQ companion SDK, in its wireless mode. The SDK must be
 * started on the main thread, so [start] and [stop] run there.
 */
class SdkGarminConnect(private val context: Context) : GarminConnect {
    private val app = IQApp(WatchLink.APP_ID)
    private val ciq: ConnectIQ = ConnectIQ.getInstance(context, ConnectIQ.IQConnectType.WIRELESS)
    private val main = Handler(Looper.getMainLooper())

    override fun start(ready: () -> Unit, gone: (String) -> Unit) {
        main.post {
            try {
                ciq.initialize(context, false, object : ConnectIQ.ConnectIQListener {
                    override fun onSdkReady() = ready()
                    override fun onInitializeError(status: ConnectIQ.IQSdkErrorStatus?) = gone("not available: $status")
                    override fun onSdkShutDown() = gone("shut down")
                })
            } catch (e: Exception) {
                gone("could not start: $e")
            }
        }
    }

    override fun stop() {
        main.post { runCatching { ciq.shutdown(context) } }
    }

    override fun listen(heard: (List<Any?>) -> Unit): Int {
        val devices = ciq.knownDevices.orEmpty()
        for (device in devices) {
            ciq.registerForAppEvents(device, app) { _, _, messages, status ->
                if (status == ConnectIQ.IQMessageStatus.SUCCESS) heard(messages.orEmpty())
            }
        }
        return devices.size
    }

    override fun send(message: Map<String, Any>, failed: () -> Unit) {
        val connected = ciq.knownDevices.orEmpty().filter { ciq.getDeviceStatus(it) == IQDevice.IQDeviceStatus.CONNECTED }
        if (connected.isEmpty()) {
            Timber.w("GarminConnect: ${message["type"]} ${message["id"] ?: ""} not sent: no watch connected")
            failed()
            return
        }
        for (device in connected) {
            ciq.sendMessage(device, app, message) { _, _, status ->
                if (status == ConnectIQ.IQMessageStatus.SUCCESS) {
                    Timber.i("GarminConnect: ${message["type"]} ${message["id"] ?: ""} delivered")
                } else {
                    Timber.w("GarminConnect: ${message["type"]} ${message["id"] ?: ""} not delivered: $status")
                    failed()
                }
            }
        }
    }
}
