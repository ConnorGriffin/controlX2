package com.harmonichq.glucose

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.harmonichq.glucose.notification.DexcomListener
import com.harmonichq.glucose.notification.LayoutRecorder
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

/**
 * A plain screen for the one-day test of the Dexcom feed. It needs no pump and
 * opens from its own launcher icon.
 */
class DexcomTestActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) { DexcomTestScreen() }
            }
        }
    }
}

@Composable
private fun DexcomTestScreen() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val store = remember { Glucose.store(context) }
    val status = remember { ListenerStatus(context) }
    val recorder = remember { LayoutRecorder(context) }
    val latest by store.changes.collectAsState()

    // Ticks every 15 seconds while the screen is showing, so ages and settings stay current.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var refresh by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                now = System.currentTimeMillis()
                refresh++
                delay(15_000)
            }
        }
    }

    val stats = remember(latest, now) {
        FeedStats.of(store.since(now - FeedStats.DAY_MS), now, store.firstTimeMs())
    }
    val access = remember(refresh) { hasNotificationAccess(context) }
    val battery = remember(refresh) { ignoresBatteryOptimization(context) }
    var record by remember { mutableIntStateOf(if (status.recordUnreadable) 1 else 0) }
    var recorded by remember(refresh) { mutableIntStateOf(recorder.count()) }

    Column(
        Modifier
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Dexcom feed", style = MaterialTheme.typography.headlineSmall)

        Text(
            latest?.let { display(it) } ?: "No reading",
            style = MaterialTheme.typography.displayMedium,
        )
        Line("Age", latest?.let { age(now - it.timeMs) } ?: "—")
        Line("Readings, last 24 h", "${stats.received} of ${stats.expected}")
        Line("Counting since", DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(stats.windowStartMs)))
        Line("Longest gap", age(stats.longestGapMs))
        Line("Last Dexcom notification", if (status.lastDexcomAtMs == 0L) "never" else age(now - status.lastDexcomAtMs) + " ago")
        Line("Last outcome", status.lastOutcome.ifEmpty { "—" })
        Line("Unreadable notifications", status.unreadableCount.toString())

        HorizontalDivider()

        Setting("Notification access", access) { openNotificationAccess(context) }
        Line("Listener", if (status.connected) "connected" else "not connected")
        Setting("Battery unrestricted", battery) { openBatterySettings(context) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Samsung never sleeping", Modifier.weight(1f))
            OutlinedButton(onClick = { openSamsungNeverSleeping(context) }) { Text("Open") }
        }

        HorizontalDivider()

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Record unreadable layouts", Modifier.weight(1f))
            Switch(checked = record == 1, onCheckedChange = {
                status.recordUnreadable = it
                record = if (it) 1 else 0
            })
        }
        Line("Layouts recorded", recorded.toString())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                DexcomListener.instance?.recordShowing()
                recorded = recorder.count()
            }) { Text("Record now") }
            OutlinedButton(enabled = recorded > 0, onClick = { shareLayouts(context, recorder.allText()) }) { Text("Share") }
            OutlinedButton(enabled = recorded > 0, onClick = {
                recorder.clear()
                recorded = 0
            }) { Text("Clear") }
        }
    }
}

@Composable
private fun Line(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, Modifier.weight(1f))
        Text(value)
    }
}

@Composable
private fun Setting(label: String, ok: Boolean, open: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Text(if (ok) "Yes" else "No", Modifier.padding(horizontal = 12.dp))
        if (ok) OutlinedButton(onClick = open) { Text("Open") } else Button(onClick = open) { Text("Fix") }
    }
}

private fun display(r: GlucoseReading): String {
    val value = when (r.bound) {
        Bound.BELOW -> "LOW"
        Bound.ABOVE -> "HIGH"
        Bound.NONE -> r.mgdl.toString()
    }
    return listOfNotNull(value, r.trend?.arrow).joinToString(" ")
}

private fun age(ms: Long): String {
    val minutes = ms / 60_000
    return if (minutes < 60) "$minutes min" else "${minutes / 60} h ${minutes % 60} min"
}

private fun hasNotificationAccess(context: Context) =
    NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

private fun ignoresBatteryOptimization(context: Context) =
    context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

private fun openNotificationAccess(context: Context) {
    val detail = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
            Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
            ComponentName(context, DexcomListener::class.java).flattenToString(),
        )
    } else null
    start(context, detail, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
}

/** The app's own battery page; "Unrestricted" there turns off battery optimization. */
private fun openBatterySettings(context: Context) {
    val app = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
    start(context, app, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
}

/** Samsung's Never sleeping apps list (developer.samsung.com/mobile/app-management.html). */
@SuppressLint("WrongConstant")
private fun openSamsungNeverSleeping(context: Context) {
    val samsung = Intent("com.samsung.android.sm.ACTION_OPEN_CHECKABLE_LISTACTIVITY")
        .setPackage("com.samsung.android.lool")
        .putExtra("activity_type", 2)
    start(context, samsung, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
}

private fun start(context: Context, vararg intents: Intent?) {
    for (intent in intents.filterNotNull()) {
        try {
            context.startActivity(intent)
            return
        } catch (e: ActivityNotFoundException) {
            continue
        } catch (e: SecurityException) {
            continue
        }
    }
}

private fun shareLayouts(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, "Share layouts"))
}
