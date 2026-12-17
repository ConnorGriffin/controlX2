package com.harmonichq.ui.dexcom

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.harmonichq.ui.components.ButtonKind
import com.harmonichq.ui.components.BackTopBar
import com.harmonichq.ui.components.CardRow
import com.harmonichq.ui.components.HarmonicButton
import com.harmonichq.ui.components.HarmonicCard
import com.harmonichq.ui.pump.ago
import com.harmonichq.ui.settings.ServiceState
import com.harmonichq.ui.theme.HarmonicColors
import com.harmonichq.ui.theme.HarmonicType
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.Instant

/**
 * Dexcom, opened from Settings. Signed out: Username and Password, then Sign in. Signed in: the
 * account and the last reading's age, then Sign out. A refused sign-in puts its amber words over
 * the boxes ("Wrong password", "Account locked", "Sign-in refused"), keeps the username, and
 * empties and highlights the password.
 */
@Composable
fun DexcomPage(dexcom: DexcomLink, onBack: () -> Unit) {
    val now = minuteClock()
    Column(Modifier.fillMaxSize()) {
        BackTopBar("Dexcom", onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            when (val account = dexcom.account) {
                is DexcomAccount.SignedIn -> {
                    val reading = lastReading(account, now)
                    HarmonicCard(Modifier.padding(top = 4.dp)) {
                        CardRow("Account", onClick = null, value = account.username)
                        CardRow("Last reading", onClick = null, value = reading.text, valueColor = reading.color, divider = true)
                    }
                    HarmonicButton(
                        "Sign out",
                        onClick = dexcom::signOut,
                        kind = ButtonKind.Secondary,
                        modifier = Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 20.dp),
                    )
                }
                else -> SignInForm(dexcom, account)
            }
        }
    }
}

@Composable
private fun SignInForm(dexcom: DexcomLink, account: DexcomAccount) {
    val refused = account as? DexcomAccount.Refused
    val stopped = refused != null
    // Neither is saved into the activity's state: what he types lives only as long as this page.
    var username by remember(account.username) { mutableStateOf(account.username) }
    var password by remember { mutableStateOf("") }
    val passwordFocus = remember { FocusRequester() }
    // Set when he taps Sign in, so each refusal empties the password, even one Dexcom gives
    // again before the page has redrawn.
    var sent by remember { mutableStateOf(false) }
    LaunchedEffect(stopped, dexcom.signingIn, sent) {
        if (dexcom.signingIn) return@LaunchedEffect
        if (stopped) {
            password = ""
            runCatching { passwordFocus.requestFocus() }
        }
        sent = false
    }
    val signIn = {
        if (username.isNotBlank() && password.isNotEmpty() && !dexcom.signingIn) {
            dexcom.signIn(username.trim(), password)
            sent = true
        }
    }
    if (refused != null) {
        Text(
            refused.words,
            style = HarmonicType.Secondary.copy(color = HarmonicColors.Amber, fontWeight = FontWeight.Medium),
            modifier = Modifier.padding(top = 4.dp),
        )
    }
    Field("Username", username, onChange = { username = it }, keyboard = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false, imeAction = ImeAction.Next))
    Field(
        "Password",
        password,
        onChange = { password = it },
        keyboard = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false, imeAction = ImeAction.Done),
        onDone = { signIn() },
        hidden = true,
        highlight = stopped && password.isEmpty(),
        modifier = Modifier.focusRequester(passwordFocus),
    )
    HarmonicButton("Sign in", onClick = signIn, enabled = !dexcom.signingIn, modifier = Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 20.dp))
}

/** A grey label over a box, 56 dp, outlined blue while he types in it or when it needs him. */
@Composable
private fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    keyboard: KeyboardOptions,
    modifier: Modifier = Modifier,
    onDone: () -> Unit = {},
    hidden: Boolean = false,
    highlight: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    Text(label, style = HarmonicType.Secondary, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = HarmonicType.Body,
        cursorBrush = SolidColor(HarmonicColors.Primary),
        keyboardOptions = keyboard,
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        visualTransformation = if (hidden) PasswordVisualTransformation() else VisualTransformation.None,
        modifier = modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }.semantics { contentDescription = label },
        decorationBox = { inner ->
            Box(
                Modifier.fillMaxWidth().height(56.dp)
                    .background(HarmonicColors.Rail, RoundedCornerShape(12.dp))
                    .border(2.dp, if (focused || highlight) HarmonicColors.Primary else HarmonicColors.Rule, RoundedCornerShape(12.dp))
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.CenterStart,
            ) { inner() }
        },
    )
}

private class Shown(val text: String, val color: androidx.compose.ui.graphics.Color)

/** The last reading's age, amber once readings have stopped coming; or amber "No reading" when there is none yet. */
private fun lastReading(account: DexcomAccount.SignedIn, now: Instant) = account.lastReading
    ?.let { Shown(ago(Duration.between(it, now).coerceAtLeast(Duration.ZERO)), if (account.readingsStopped) HarmonicColors.Amber else HarmonicColors.Meta) }
    ?: Shown("No reading", HarmonicColors.Amber)

/**
 * What Settings' Dexcom row says: the last reading's age, or "Not signed in"; amber, with the
 * page's words, when Dexcom refused the sign-in or readings have stopped coming.
 */
internal fun DexcomAccount.settingsState(now: Instant): ServiceState = when (this) {
    is DexcomAccount.SignedOut -> ServiceState.Working("Not signed in")
    is DexcomAccount.Refused -> ServiceState.Stopped(words)
    is DexcomAccount.SignedIn -> lastReading(this, now).let {
        if (lastReading == null || readingsStopped) ServiceState.Stopped(it.text) else ServiceState.Working(it.text)
    }
}

/**
 * The time now, read at each redraw, and redrawn each minute while the app is in front, so an age
 * stays true.
 */
@Composable
internal fun minuteClock(): Instant {
    var minutes by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(60_000)
                minutes++
            }
        }
    }
    @Suppress("UNUSED_EXPRESSION") minutes // Read so each tick redraws.
    return Instant.now()
}
