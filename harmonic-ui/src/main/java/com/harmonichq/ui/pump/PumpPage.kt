package com.harmonichq.ui.pump

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.harmonichq.ui.components.HarmonicCard
import com.harmonichq.ui.components.TopBar
import com.harmonichq.ui.theme.HarmonicColors
import com.harmonichq.ui.theme.HarmonicIcons
import com.harmonichq.ui.theme.HarmonicType
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A t:slim X2 cartridge holds 300 units; Insulin left's bar is measured against it. */
private const val CartridgeUnits = 300

/**
 * The Pump tab, read only: alerts, insulin left, battery, Control-IQ, site and cartridge,
 * sensor, the active profile and the connection. Alerts are cleared on the pump.
 *
 * Not connected, an amber row on top opens pairing and the last values stay, grey, under
 * "As of" the time the pump last answered. [onPair] opens Before you pair.
 */
@Composable
fun PumpPage(
    pump: PumpLink,
    onSettings: () -> Unit,
    onPair: () -> Unit,
    now: Instant = Instant.now(),
) {
    // Each minute while the app is in front, as ControlX2's Dashboard reads; not in the background.
    // The profile is read on opening and on each return to the front only.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(pump, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            pump.refresh(profile = true)
            while (true) {
                delay(60_000)
                pump.refresh(profile = false)
            }
        }
    }
    val s = pump.status
    val live = s.connected
    Column(Modifier.fillMaxSize()) {
        TopBar("Pump", onSettings)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!live) {
                StateCard(HarmonicIcons.Unlink, "Not connected", HarmonicColors.Amber, onClick = onPair)
                if (s.asOf != null) {
                    Text("As of ${clock(s.asOf)}", style = HarmonicType.Secondary, modifier = Modifier.padding(top = 8.dp))
                }
            }
            if (s.alerts.isNotEmpty()) Alerts(s.alerts, live)
            if (s.insulinLeft != null || s.battery != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Meter(
                        HarmonicIcons.Vial, "Insulin left", s.insulinLeft, "U",
                        fraction = (s.insulinLeft ?: 0) / CartridgeUnits.toFloat(),
                        low = s.insulinLow, live = live, modifier = Modifier.weight(1f),
                    )
                    Meter(
                        HarmonicIcons.Battery, "Battery", s.battery, "%",
                        fraction = (s.battery ?: 0) / 100f,
                        low = s.batteryLow, live = live, modifier = Modifier.weight(1f),
                    )
                }
            }
            val rows = listOfNotNull(
                s.controlIQ?.let { "Control-IQ" to if (it) "On" else "Off" },
                s.cartridgeFilled?.let { "Site and cartridge" to ago(Duration.between(it, LocalDateTime.ofInstant(now, ZoneId.systemDefault()))) },
                s.sensorEnds?.let { "Sensor" to left(Duration.between(now, it)) },
            )
            if (rows.isNotEmpty()) {
                HarmonicCard {
                    rows.forEachIndexed { i, (name, value) -> InfoRow(name, value, live, divider = i > 0) }
                }
            }
            s.profile?.let { Profile(it, live) }
            if (live) {
                HarmonicCard {
                    Row(
                        Modifier.fillMaxWidth().clickable(onClick = onPair).height(50.dp).padding(start = 16.dp, end = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Connection", style = HarmonicType.Body, modifier = Modifier.weight(1f))
                        Text("Connected", style = HarmonicType.Secondary)
                        Spacer(Modifier.width(8.dp))
                        Icon(HarmonicIcons.Next, contentDescription = null, tint = HarmonicColors.Meta, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

/** A 60 dp card holding one state: an icon and words in one colour, and a chevron when it opens something. */
@Composable
private fun StateCard(icon: ImageVector, text: String, color: Color, onClick: (() -> Unit)? = null) {
    HarmonicCard(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier) {
        Row(
            Modifier.fillMaxWidth().height(60.dp).padding(start = 16.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(24.dp))
            Text(text, style = HarmonicType.Body.copy(color = color, fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f))
            if (onClick != null) Icon(HarmonicIcons.Next, contentDescription = null, tint = HarmonicColors.Meta, modifier = Modifier.size(18.dp))
        }
    }
}

/** The pump's alerts, one row each, with when the app first saw it. Grey when not connected. */
@Composable
private fun Alerts(alerts: List<PumpAlert>, live: Boolean) {
    val color = if (live) HarmonicColors.Amber else HarmonicColors.Meta
    HarmonicCard {
        alerts.forEachIndexed { i, alert ->
            if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), thickness = 1.dp, color = HarmonicColors.Rule)
            Row(
                Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(HarmonicIcons.Warn, contentDescription = null, tint = color, modifier = Modifier.size(24.dp))
                Text(alert.name, style = HarmonicType.Body.copy(color = color, fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f))
                Text(clock(alert.seen), style = HarmonicType.Secondary.copy(fontSize = 13.sp))
            }
        }
    }
}

/** Insulin left or battery: a label, the number and its unit, and a bar. Amber when the pump says it is low. */
@Composable
private fun Meter(
    icon: ImageVector,
    label: String,
    value: Int?,
    unit: String,
    fraction: Float,
    low: Boolean,
    live: Boolean,
    modifier: Modifier,
) {
    val color = when {
        !live -> HarmonicColors.Meta
        low -> HarmonicColors.Amber
        else -> HarmonicColors.Ink
    }
    val fill = when {
        !live -> HarmonicColors.Handle
        low -> HarmonicColors.Amber
        else -> HarmonicColors.Primary
    }
    Column(
        modifier
            .background(HarmonicColors.Surface, RoundedCornerShape(16.dp))
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, contentDescription = null, tint = HarmonicColors.Meta, modifier = Modifier.size(18.dp))
            Text(label, style = HarmonicType.Secondary.copy(fontSize = 13.sp))
        }
        Row(Modifier.padding(top = 6.dp).height(40.dp), verticalAlignment = Alignment.Bottom) {
            Text(
                value?.toString() ?: "",
                style = HarmonicType.Title.copy(fontSize = 34.sp, lineHeight = 40.sp, color = color),
            )
            Text(" $unit", style = HarmonicType.Body.copy(color = HarmonicColors.Meta), modifier = Modifier.padding(bottom = 4.dp))
        }
        Box(Modifier.padding(top = 10.dp).fillMaxWidth().height(6.dp).background(HarmonicColors.Rule, RoundedCornerShape(3.dp))) {
            Box(
                Modifier
                    .fillMaxWidth(fraction.coerceIn(0.02f, 1f))
                    .fillMaxHeight()
                    .background(fill, RoundedCornerShape(3.dp)),
            )
        }
    }
}

/** A row that opens nothing: its name and its value. Grey when not connected. */
@Composable
private fun InfoRow(name: String, value: String, live: Boolean, divider: Boolean) {
    if (divider) HorizontalDivider(Modifier.padding(horizontal = 16.dp), thickness = 1.dp, color = HarmonicColors.Rule)
    Row(
        Modifier.fillMaxWidth().height(50.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(name, style = if (live) HarmonicType.Body else HarmonicType.Body.copy(color = HarmonicColors.Meta), modifier = Modifier.weight(1f))
        Text(value, style = HarmonicType.Secondary)
    }
}

/**
 * The active profile: one row per segment. Units sit in the column headings and plain numbers
 * under them, so a correction factor cannot be read as a carb ratio.
 */
@Composable
private fun Profile(profile: PumpProfile, live: Boolean) {
    val ink = if (live) HarmonicColors.Ink else HarmonicColors.Meta
    HarmonicCard {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(profile.name, style = HarmonicType.Body.copy(color = ink, fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f))
                Text("Active profile", style = HarmonicType.Secondary.copy(fontSize = 13.sp))
            }
            Row(Modifier.padding(top = 10.dp, bottom = 2.dp)) {
                Spacer(Modifier.width(84.dp))
                Heading("Basal", "U/h", Modifier.weight(1f))
                Heading("Carb ratio", "g/U", Modifier.weight(1f))
                Heading("Correction", "mg/dL/U", Modifier.width(72.dp), TextAlign.End)
            }
            profile.segments.forEachIndexed { i, seg ->
                if (i > 0) HorizontalDivider(thickness = 1.dp, color = HarmonicColors.Rule)
                Row(Modifier.height(38.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(start(seg.startMinutes), style = HarmonicType.Secondary, modifier = Modifier.width(84.dp))
                    Text(basal(seg.basalMilliunits), style = HarmonicType.Secondary.copy(color = ink, fontWeight = FontWeight.SemiBold), modifier = Modifier.weight(1f))
                    Text(carbRatio(seg.carbRatioThousandths), style = HarmonicType.Secondary.copy(color = ink), modifier = Modifier.weight(1f))
                    Text(seg.correction.toString(), style = HarmonicType.Secondary.copy(color = ink), modifier = Modifier.width(72.dp), textAlign = TextAlign.End)
                }
            }
        }
    }
}

@Composable
private fun Heading(name: String, unit: String, modifier: Modifier, align: TextAlign = TextAlign.Start) {
    Column(modifier) {
        Text(name, style = HarmonicType.Label, textAlign = align, modifier = Modifier.fillMaxWidth())
        Text(unit, style = HarmonicType.Label, textAlign = align, modifier = Modifier.fillMaxWidth())
    }
}

private val Clock = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
private val Hour = DateTimeFormatter.ofPattern("h a", Locale.US)

private fun clock(at: Instant) = Clock.format(at.atZone(ZoneId.systemDefault()))

private fun start(minutes: Int): String {
    val t = LocalTime.of(minutes / 60 % 24, minutes % 60)
    return if (t.minute == 0) Hour.format(t) else Clock.format(t)
}

/** Basal as the pump shows it, two decimals: 800 milliunits is 0.80. */
private fun basal(milliunits: Int) = String.format(Locale.US, "%.2f", milliunits / 1000.0)

/** The carb ratio in grams per unit, with no trailing zeros: 10000 is 10, 7500 is 7.5. */
private fun carbRatio(thousandths: Long) = BigDecimal.valueOf(thousandths, 3).stripTrailingZeros().toPlainString()

internal fun ago(d: Duration) = "${span(d)} ago"

private fun left(d: Duration) = if (d.isNegative) "Ended" else "${span(d)} left"

private fun span(d: Duration) = when {
    d.toDays() >= 1 -> plural(d.toDays(), "day")
    d.toHours() >= 1 -> plural(d.toHours(), "hour")
    else -> "${d.toMinutes()} min"
}

private fun plural(n: Long, word: String) = if (n == 1L) "1 $word" else "$n ${word}s"
