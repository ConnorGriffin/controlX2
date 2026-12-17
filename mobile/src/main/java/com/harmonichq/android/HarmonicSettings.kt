package com.harmonichq.android

import com.harmonichq.ui.settings.ServiceState
import com.harmonichq.ui.settings.SettingsStatus
import com.jwoglom.controlx2.Prefs

/**
 * What Settings shows for each service. Dexcom and the watch link are not built yet. Tandem Source
 * is ControlX2's upload, which keeps no record of its last sync, so its row says only whether it is on.
 */
fun harmonicSettings(prefs: Prefs) = SettingsStatus(
    tandemSource = ServiceState.Working(if (prefs.tandemSourceUploadEnabled()) "On" else "Off"),
)
