package com.harmonichq.android

import android.content.Context
import com.jwoglom.controlx2.Prefs
import com.jwoglom.pumpx2.pump.PumpState

/**
 * What ControlX2's setup screens would set, set by Harmonic, which shows none of them.
 *
 * On the first launch, ControlX2's FirstLaunch Agree: its service may start and its pump finder
 * looks for the pump, so Harmonic's pairing has a service to pair through. Every time, insulin
 * delivery actions on, in ControlX2's preference and in PumpX2, which refuses to send a bolus
 * without it: Harmonic boluses from the phone and the watch with no confirmation and no cap beyond
 * the pump's own (Connor's decision), and never shows ControlX2's App Setup, where it is turned on.
 *
 * Called as the app opens, as its service starts and when Harmonic's pairing finishes.
 */
object InsulinActionsOn {
    fun apply(context: Context) {
        val prefs = Prefs(context)
        if (!prefs.tosAccepted()) {
            prefs.setTosAccepted(true)
            prefs.setServiceEnabled(true)
            prefs.setPumpFinderServiceEnabled(true)
        }
        prefs.setInsulinDeliveryActions(true)
        PumpState.enableActionsAffectingInsulinDelivery()
    }
}
