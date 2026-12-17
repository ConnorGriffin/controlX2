package com.harmonichq.android

import com.harmonichq.ui.settings.ServiceState
import com.harmonichq.ui.settings.SettingsStatus
import com.jwoglom.controlx2.Prefs

/**
 * What Settings shows for each service, read each time Settings opens or the app returns to it.
 * Dexcom's row follows [GlucoseDexcomLink]. Watch stays hidden until its ticket wires it up (A6). Tandem Source is
 * ControlX2's upload, which records no failures, so its row says only whether it is on; its amber
 * state waits for the upload to record one (A15).
 */
fun harmonicSettings(prefs: Prefs) = SettingsStatus(
    tandemSource = ServiceState.Working(if (prefs.tandemSourceUploadEnabled()) "On" else "Off"),
)
