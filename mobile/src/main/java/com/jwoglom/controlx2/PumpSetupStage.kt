package com.jwoglom.controlx2

import timber.log.Timber

/** Where pairing has got to, as the service reports it. Moved out of ControlX2's PumpSetup screen. */
enum class PumpSetupStage(val step: Int, val description: String) {
    PERMISSIONS_NOT_GRANTED(0, "Permissions not granted"),
    WAITING_PUMP_FINDER_INIT(1, "Waiting for PumpFinder init"),
    PUMP_FINDER_SEARCHING_FOR_PUMPS(1, "Searching for Tandem pumps"),
    PUMP_FINDER_SELECT_PUMP(2, "Select a pump to connect to"),

    PUMP_FINDER_TSLIM_CHOOSE_PAIRING_CODE_TYPE(3, "t:slim X2: choose pairing code type"),
    PUMP_FINDER_TSLIM_ENTER_PAIRING_CODE(4, "t:slim X2: enter pairing code"),

    PUMP_FINDER_MOBI_PLACE_ON_CHARGING_PAD(3, "Mobi: place pump on charging pad"),
    PUMP_FINDER_MOBI_PICK_UP_AND_TAP(4, "Mobi: pick up and double-tap"),
    PUMP_FINDER_MOBI_ENTER_PAIRING_CODE(5, "Mobi: enter pairing PIN"),
    WAITING_PUMP_FINDER_CLEANUP(5, "Establishing connection: Waiting for PumpFinder to clean up"),
    WAITING_PUMPX2_INIT(5, "Establishing connection: Waiting for PumpX2 init"),
    PUMPX2_SEARCHING_FOR_PUMP(5, "Establishing connection: Searching for pump"),
    PUMPX2_PUMP_DISCONNECTED(5, "Pump disconnected, reconnecting"),
    PUMPX2_PUMP_DISCOVERED(5, "Establishing connection: Pump discovered, connecting"),
    PUMPX2_PUMP_MODEL_METADATA(5, "Establishing connection: Initial pump metadata received"),
    PUMPX2_INITIAL_PUMP_CONNECTION(6, "Establishing connection: Initial connection established"),
    PUMPX2_WAITING_FOR_PAIRING_CODE(6, "Establishing connection: Waiting to send pairing code"),
    PUMPX2_SENDING_PAIRING_CODE(6, "Establishing connection: Sending pairing code"),
    PUMPX2_INVALID_PAIRING_CODE(4, "Invalid pairing code"),
    PUMPX2_PUMP_CONNECTED(7, "Pairing code accepted"),
    ;

    fun nextStage(stage: PumpSetupStage): PumpSetupStage {
        Timber.d("PumpSetupStage.nextStage(%s) from %s", stage, this)
        if (stage == PUMPX2_INVALID_PAIRING_CODE) {
            return stage
        }

        if (this == PUMPX2_SENDING_PAIRING_CODE && stage == PUMPX2_PUMP_DISCONNECTED) {
            return PUMPX2_INVALID_PAIRING_CODE
        }

        if (this == PUMPX2_INVALID_PAIRING_CODE && stage.ordinal < PUMPX2_INVALID_PAIRING_CODE.ordinal) {
            return this
        }

        if (stage == PUMPX2_PUMP_DISCONNECTED) {
            return stage
        }

        if (ordinal < stage.ordinal) {
            return stage
        }

        return this
    }

    fun previousStage(): PumpSetupStage {
        return when (this) {
            PUMP_FINDER_TSLIM_ENTER_PAIRING_CODE -> PUMP_FINDER_TSLIM_CHOOSE_PAIRING_CODE_TYPE
            PUMP_FINDER_MOBI_PLACE_ON_CHARGING_PAD -> PUMP_FINDER_SELECT_PUMP
            PUMP_FINDER_MOBI_PICK_UP_AND_TAP -> PUMP_FINDER_MOBI_PLACE_ON_CHARGING_PAD
            PUMP_FINDER_MOBI_ENTER_PAIRING_CODE -> PUMP_FINDER_MOBI_PLACE_ON_CHARGING_PAD
            else -> values().getOrElse(ordinal - 1) { this }
        }
    }
}

