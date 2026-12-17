package com.jwoglom.controlx2.testutil

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.Service
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowService

/** A service Android refuses to bring to the foreground, as Android 12+ does for a start from the background. */
@Implements(Service::class)
class RefusingForegroundService : ShadowService() {
    @Implementation
    override fun startForeground(id: Int, notification: Notification, foregroundServiceType: Int) {
        throw ForegroundServiceStartNotAllowedException("refused in the background")
    }
}
