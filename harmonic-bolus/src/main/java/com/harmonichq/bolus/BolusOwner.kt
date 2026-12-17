package com.harmonichq.bolus

import android.os.SystemClock

/**
 * Who owns the bolus in flight: nobody, ControlX2's own screens, or Harmonic.
 * Pump replies carry no request id, so the two must never have a bolus in
 * flight at once. One instance per process, [process], is shared by both.
 *
 * ControlX2 holds it for [controlX2Acts]'s hold after each of its bolus steps,
 * which covers its own confirmation window. Harmonic holds it while any of its
 * boluses is in progress.
 */
class BolusOwner(private val clockMs: () -> Long = { SystemClock.elapsedRealtime() }) {
    enum class Who { NONE, CONTROLX2, HARMONIC }

    private var harmonic = false
    private var controlX2Until = Long.MIN_VALUE

    @Synchronized
    fun who(): Who = when {
        harmonic -> Who.HARMONIC
        clockMs() < controlX2Until -> Who.CONTROLX2
        else -> Who.NONE
    }

    /**
     * ControlX2 is about to take a bolus step: ask permission, start, or send a
     * confirmed bolus. False while Harmonic owns the bolus in flight, and then
     * ControlX2 must not go on. Otherwise ControlX2 owns it for [holdMs].
     */
    @Synchronized
    fun controlX2Acts(holdMs: Long): Boolean {
        if (harmonic) return false
        controlX2Until = maxOf(controlX2Until, clockMs() + holdMs)
        return true
    }

    /** Harmonic takes the bolus in flight; false while ControlX2 owns it. */
    @Synchronized
    internal fun harmonicTakes(): Boolean {
        if (who() == Who.CONTROLX2) return false
        harmonic = true
        return true
    }

    @Synchronized
    internal fun harmonicDone() {
        harmonic = false
    }

    companion object {
        /** The one owner record for this process. */
        val process = BolusOwner()
    }
}
