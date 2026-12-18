package com.harmonichq.oref

import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * The pump's clock. The pump dates everything by its own wall clock in [zone], and that clock
 * drifts: it runs [behind] the phone (negative when it runs ahead). oref0 works on the phone's
 * time, so every time the pump gives is moved onto it here. A bolus dated minutes early would slip
 * past oref0's wait after a bolus and be counted as more absorbed than it is (issue #85).
 */
data class PumpClock(val zone: ZoneId, val behind: Duration = Duration.ZERO) {
    /** The phone's instant for a wall-clock time the pump gave. */
    fun instant(wallClock: LocalDateTime): Instant = wallClock.atZone(zone).toInstant() + behind

    /** The pump's wall clock at the phone's [instant]. */
    fun wallClock(instant: Instant): LocalDateTime = (instant - behind).atZone(zone).toLocalDateTime()

    companion object {
        /** The clock as measured: the pump said its wall clock read [pumpNow] when the phone's clock read [phoneNow]. */
        fun measured(zone: ZoneId, pumpNow: LocalDateTime, phoneNow: Instant) =
            PumpClock(zone, Duration.between(pumpNow.atZone(zone).toInstant(), phoneNow))
    }
}
