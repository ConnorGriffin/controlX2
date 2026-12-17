package com.harmonichq.bolus

import android.os.SystemClock
import androidx.lifecycle.LifecycleOwner
import com.jwoglom.controlx2.presentation.DataStore
import com.jwoglom.controlx2.presentation.screens.sections.bolusCalcDecision
import com.jwoglom.controlx2.presentation.screens.sections.buildBolusCalculator
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.calculator.BolusCalcCondition
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.BolusCalcDataSnapshotRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.LastBGRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * ControlX2's Bolus window calculator, as a [BolusQuotes]: the same
 * `buildBolusCalculator` and `bolusCalcDecision` over the same pump answers,
 * which `MainActivity` keeps in ControlX2's [DataStore].
 *
 * The pump's bolus settings and insulin on board are asked for again when
 * they are over a minute old, never from the cache, as the Bolus window does.
 * The blood sugar is Harmonic's own (Dexcom Share, or what he typed); with
 * none, the pump's last blood sugar is left out too, so the dose is for the
 * carbs alone. No condition is excluded: Harmonic asks none of the Bolus
 * window's questions, so the calculator's own choices stand.
 *
 * Build it on the main thread: it follows [DataStore]'s LiveData for as long
 * as [owner] lives.
 */
class ControlX2Quotes(
    owner: LifecycleOwner,
    private val ds: DataStore,
    private val sendPumpCommands: (SendType, List<Message>) -> Unit,
    private val clockMs: () -> Long = SystemClock::elapsedRealtime,
    private val waitMs: Long = 10_000,
) : BolusQuotes {
    @Volatile private var settingsAt: Long? = null
    @Volatile private var lastBgAt: Long? = null

    init {
        ds.bolusCalcDataSnapshot.observe(owner) { settingsAt = it?.let { clockMs() } }
        ds.bolusCalcLastBG.observe(owner) { lastBgAt = it?.let { clockMs() } }
    }

    override suspend fun quote(carbs: Int, bloodSugar: Int?): Quote? {
        if (!fresh()) {
            sendPumpCommands(SendType.STANDARD, listOf(BolusCalcDataSnapshotRequest(), LastBGRequest()))
            withTimeoutOrNull(waitMs) { while (!fresh()) delay(100) } ?: return null
        }
        val settings = ds.bolusCalcDataSnapshot.value ?: return null
        val calculator = buildBolusCalculator(settings, ds.bolusCalcLastBG.value?.takeIf { bloodSugar != null }, null, carbs, bloodSugar)
        val decision = bolusCalcDecision(calculator, null) ?: return null
        val units = decision.units
        // The correction as the calculator applied it: none when insulin on board holds it back.
        val applied = decision.conditions.any { it == BolusCalcCondition.POSITIVE_BG_CORRECTION || it == BolusCalcCondition.NEGATIVE_BG_CORRECTION }
        return Quote.of(
            carbs, bloodSugar, units.total, units.fromCarbs, if (applied) units.fromBG else 0.0, units.fromIOB,
            carbRatio = settings.carbRatio, target = settings.targetBg, correctionFactor = settings.isf,
        )
    }

    private fun fresh(): Boolean {
        val now = clockMs()
        return listOf(settingsAt, lastBgAt).all { it != null && now - it < FRESH_MS }
    }

    companion object {
        /** How long the pump's bolus settings and insulin on board are used before they are asked for again. */
        const val FRESH_MS = 60_000L
    }
}
