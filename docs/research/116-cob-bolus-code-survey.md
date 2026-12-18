# Carbs on board and recommended-bolus code: a source survey

Issue #116. An engineering note on what the code does. It gives no dosing guidance. Read at
Harmonic `origin/main` 3c44beb5; paths below are relative to it unless a link names a commit.

## Summary

oref0, as vendored, already computes carbs on board (COB) for Harmonic on every Suggestion, from the carbs, boluses, basal and glucose history Harmonic supplies, but Harmonic uses only its SMB, `insulinReq` and `COB` outputs; nothing in the Bolus panel or Pre-bolus reads it. Loop, AndroidAPS and Trio each build the manual-bolus amount differently: Loop doses from a predicted-glucose curve that includes carb absorption, AndroidAPS adds `COB / carb ratio` as its own line, and Trio adds `(COB + entered carbs) / carb ratio` and subtracts IOB. All three clamp to a max bolus, and Loop and Trio refuse or zero the dose below a glucose floor. Harmonic's amount is the pump calculator's `Quote` (carbs + correction + on-board line, floored to a hundredth) with Pre-bolus's below-target part added; neither sees COB. Any option that feeds COB or a forecast into the amount adds a second dose calculation beside the pump's, so it needs the clamps the three projects use and a decision on which calculator is authoritative.

## oref0 COB in Harmonic

**Pipeline.** `advise.js` runs oref0's IOB, meal and determine-basal steps in order ([advise.js:88-105](../../harmonic-oref/src/main/resources/harmonic-oref/advise.js)). The meal step is `lib/meal/total.js`, which calls `detectCarbAbsorption` in `lib/determine-basal/cob.js`.

**Inputs to the COB function** (`recentCarbs(opts, time)`, [total.js:6-31](../../harmonic-oref/src/main/resources/oref0/lib/meal/total.js)):

- `treatments`: carb entries, from `lib/meal/history.js` ([history.js:19-139](../../harmonic-oref/src/main/resources/oref0/lib/meal/history.js)), which merges Nightscout-style carb records, pump-history Bolus and BolusWizard entries and journal markers, dropping same-timestamp duplicates (within 2 s). A BolusWizard entry counts only if a bolus shares its timestamp (history.js:119-131).
- `glucose` (CGM, newest first), `pumphistory` (boluses and temp basals, for IOB), `basalprofile`, and `profile` (ISF segments, `carb_ratio`, `dia`, `min_5m_carbimpact`, `maxCOB`).

**How absorption is inferred** ([cob.js:8-211](../../harmonic-oref/src/main/resources/oref0/lib/determine-basal/cob.js)):

1. Glucose is bucketed to 5-minute points, interpolating gaps up to 4 h (cob.js:81-101), only for the 6 h after the meal (cob.js:55-62).
2. For each point, expected glucose change from insulin (`bgi = -activity * sens * 5`, cob.js:151) is subtracted from the actual change; the remainder is the deviation (cob.js:154).
3. For each point after the meal, carb impact is `max(deviation, currentDeviation/2, min_5m_carbimpact)` (cob.js:190), converted to grams with `carb_ratio / sens` (cob.js:191) and summed into `carbsAbsorbed`. So absorption is never assumed to be below `min_5m_carbimpact` (default 8 mg/dL per 5 min, [profile/index.js:35](../../harmonic-oref/src/main/resources/oref0/lib/profile/index.js)).
4. `total.js` walks carb entries from the last 6 h, newest first, and takes the largest `carbs - carbsAbsorbed` across them as `mealCOB` (total.js:46-93).

**Output**: `{carbs, nsCarbs, bwCarbs, journalCarbs, mealCOB (rounded g), currentDeviation, maxDeviation, minDeviation, slopeFromMaxDeviation, slopeFromMinDeviation, allDeviations, lastCarbTime, bwFound}` (total.js:126-140).

**Hard-coded limits in the meal step.** `mealCOB` is capped at `profile.maxCOB` (default 120 g, profile/index.js:28-31; total.js:107-112). It is set to 0 if `currentDeviation` or `maxDeviation` is null (the "zombie carb" guard, total.js:114-124). Carbs older than 6 h are ignored (total.js:48-52).

**How determine-basal uses it.**

- Forecasts: the COB and UAM glucose curves, using current carb impact (capped at an assumed 30 g/h, determine-basal.js:480-485), remaining carbs (capped by `remainingCarbsCap`, default 90 g, :516-522) and a 20 g/h assumed rate (:494).
- SMB enablement: `enableSMB_with_COB` / `enableSMB_after_carbs` read `mealCOB` / `carbs` (:82-100); Harmonic sets `enableSMB_always`, so these are not what gates SMB here.
- SMB size cap: when IOB exceeds `mealCOB / carb_ratio`, `maxBolus` becomes basal minutes (`maxUAMSMBBasalMinutes`); otherwise `maxSMBBasalMinutes` ([:1076-1095](../../harmonic-oref/src/main/resources/oref0/lib/determine-basal/determine-basal.js)). One SMB is then `min(insulinReq/2, maxBolus)`, floored to the increment (:1100). `insulinReq` is `(min(minPredBG, eventualBG) - target) / sens`, cut to `max_iob - IOB` (:1058-1063).

**What Harmonic supplies** ([Oref0Inputs.kt:12-23](../../harmonic-oref/src/main/java/com/harmonichq/oref/Oref0Inputs.kt), [Oref0History.kt:61-110](../../harmonic-oref/src/main/java/com/harmonichq/oref/Oref0History.kt), [docs/oref0.md](../oref0.md)):

| oref0 input | Supplied? | Source |
| --- | --- | --- |
| Glucose | yes | `cgm_readings`, plus Dexcom Share, deduplicated within 150 s |
| Boluses | yes | every `bolus_events` row with insulin > 0, Control-IQ's automatic ones included |
| Basal | yes | every `basal_events` row, as temp basals at the rate the pump ran |
| Carbs | yes | `bolus_events.carbs` where the bolus delivered insulin, plus `carb_entries` (watch/phone logs); cancelled boluses' carbs left out |
| Profile | yes | latest `profile_settings` capture: basal, ISF, carb ratio, target per segment; DIA |
| `max_iob`, `maxBasal` | yes | Settings; `max_basal` only shapes the unused temp basal |
| Preferences | partly | `enableSMB_always`, `enableUAM`, `bolus_increment` 0.05, `curve` rapid-acting; everything else oref0 default, so `maxCOB` 120, `min_5m_carbimpact` 8 |
| Autosens | neutral | ratio 1 ([advise.js:104](../../harmonic-oref/src/main/resources/harmonic-oref/advise.js)) |
| Temp targets, reservoir, insulin peak time | no | not in the store |

History window is 12 h ([Oref0History.kt:49](../../harmonic-oref/src/main/java/com/harmonichq/oref/Oref0History.kt)).

**What reaches the app.** `Oref0Suggestion` exposes `cob`, `iob`, `insulinReq`, `eventualBg`, the four forecast curves and `smbUnits` ([Oref0Suggestion.kt:6-34](../../harmonic-oref/src/main/java/com/harmonichq/oref/Oref0Suggestion.kt)); `Oref0.read` fills `cob` from `COB` or `meal.mealCOB` ([Oref0.kt:75-100](../../harmonic-oref/src/main/java/com/harmonichq/oref/Oref0.kt)). The class doc says it is advice only and reaches no pump or bolus layer.

**Data-quality points visible in the code** (not tested against real Tandem data here):

- Carbs entered on the pump arrive on `bolus_events` and count as oref0 `carbs` entries; the BolusWizard-without-insulin path in history.js is not used because Harmonic passes `carbs` records directly.
- Control-IQ automatic boluses count as insulin in IOB and in `bgi`, but have no carbs; they therefore shift the deviation, which shifts inferred absorption.
- Basal rows are priced against the profile in force now, not when each ran ([docs/oref0.md](../oref0.md), "What oref0 needs…"), so a profile change inside the window skews `bgi` and so COB.
- With no carb entry in the last 6 h `mealCOB` is 0 and oref0's UAM path covers unannounced meals; UAM has no COB figure.

## How the three projects compute a recommended amount

Pinned commits: Loop [`LoopKit/LoopAlgorithm@14bb5e1`](https://github.com/LoopKit/LoopAlgorithm/tree/14bb5e1c93ee0c749a0688bf7e5e49b9a63e07be), AndroidAPS [`nightscout/AndroidAPS@9c8787b`](https://github.com/nightscout/AndroidAPS/tree/9c8787bc00cd6c82cdd8bce87135f9073fd05c6f), Trio [`nightscout/Trio@0b29cd5`](https://github.com/nightscout/Trio/tree/0b29cd53415e7f0e668677749cad8daf81c68c2f).

| | Loop | AndroidAPS | Trio |
| --- | --- | --- | --- |
| Function | [`insulinCorrection` / `recommendManualBolus`](https://github.com/LoopKit/LoopAlgorithm/blob/14bb5e1c93ee0c749a0688bf7e5e49b9a63e07be/Sources/LoopAlgorithm/Insulin/DoseMath.swift#L194-L290) and [`LoopAlgorithm.swift` L796-L810](https://github.com/LoopKit/LoopAlgorithm/blob/14bb5e1c93ee0c749a0688bf7e5e49b9a63e07be/Sources/LoopAlgorithm/LoopAlgorithm.swift#L796-L810) | [`BolusWizard.doCalc`](https://github.com/nightscout/AndroidAPS/blob/9c8787bc00cd6c82cdd8bce87135f9073fd05c6f/core/objects/src/commonMain/kotlin/app/aaps/core/objects/wizard/BolusWizard.kt#L146-L285) | [`calculateInsulin`](https://github.com/nightscout/Trio/blob/0b29cd53415e7f0e668677749cad8daf81c68c2f/Trio/Sources/Services/BolusCalculator/BolusCalculationManager.swift#L381-L470) |
| Is COB an input? | Not as a number. `carbEntries`, glucose, doses and carb ratio go into a glucose forecast (`generatePrediction`); carb absorption is an effect in the forecast. | Yes: `cob` and a `useCob` flag. | Yes: `cob` (from the latest oref determination) plus entered `carbs`. |
| Other inputs | glucose history, doses (IOB through the insulin effect), sensitivity and correction-range timelines, suspend threshold, max bolus | BG, target low/high, ISF, carb ratio, 15 min trend (optional), bolus and basal IOB (optional), manual correction, percentage, super bolus (optional) | current BG, target, ISF, carb ratio, IOB, 15 min delta, `maxCOB`, `maxIOB`, `maxBolus`, `minPredBG`, fraction and reduced-bolus factors |
| Structure | Per forecast point after the dose time, units = (predicted glucose − target) / (share of insulin effect remaining × sensitivity); the smallest positive value across the horizon is the recommendation; target ramps from suspend threshold up to the correction range. | Sum of BG part, trend part, `carbs/ic`, `cob/ic` and −IOB; BG/trend/carbs/COB lines scaled by a percentage, IOB and manual correction not scaled (L248-259). | `targetDiff/isf − IOB + wholeCOB/carbRatio + delta/isf`, where `wholeCOB = min(COB + carbs, maxCOB)`, then × fraction, × optional reduced-bolus factor, + optional super bolus (L386-443). |
| Hard-coded caps and checks | `min(maxBolus, max(0, units))` (DoseMath.swift L86-90); a forecast point below the suspend threshold returns `.suspend` and a notice; notice if current glucose is below target (LoopAlgorithm.swift L802-807); preconditions that the forecast covers the insulin duration. | Negative total set to 0 with a "carbs equivalent" (L272-275); percentage clamped 10-250 (L465-467); correction clamped to ± max bolus allowed (L473-474); result then passes `constraintChecker.applyBolusConstraints` (L284); rounded to pump step (L280-281). | No recommendation (0) if current BG < 54, `minPredBG` < 54, or the last loop is stale; floor at 0, then `min(maxBolus)`, then `min(maxIOB − IOB)`, then pump rounding (L451-470); COB capped by `maxCOB` (L395). |

One-line quotes: Loop `amount: Swift.min(maxBolus, Swift.max(0, units))`; AndroidAPS `insulinFromCOB = if (useCob) (cob / ic) else 0.0`; Trio `let wholeCob = min(Decimal(input.cob) + input.carbs, input.maxCOB)`.

Reading across the three: in AndroidAPS and Trio, COB adds insulin (the whole remaining meal) and IOB subtracts, so insulin already given for the meal nets against it; the net is a simple sum. Loop reaches an equivalent netting through the forecast, where active insulin pulls glucose down and remaining carbs push it up.

## Harmonic today

**Quote** ([BolusQuotes.kt:31-79](../../harmonic-bolus/src/main/java/com/harmonichq/bolus/BolusQuotes.kt)). `ControlX2Quotes` asks the pump's calculator (PumpX2 as used by ControlX2) for `quote(carbs, bloodSugar)` and gets back three doubles: the total, the part from carbs and the part from blood sugar, plus the pump's carb ratio, target and correction factor. `Quote.of` floors each to a hundredth (L66-67, L77), takes `beyondCarbs = dose − forCarbs`, and splits it into `forBloodSugar` and `onBoard` (L68-72): `onBoard` is whatever the calculator took off for insulin on board, never positive. Dose, `forCarbs`, `forBloodSugar` and `onBoard` add up exactly. With no blood sugar the dose is carbs only, with no correction and nothing off for insulin on board (L13-16). The calculator has no COB concept; its IOB subtraction is all active insulin, whatever it was given for.

**Pre-bolus** ([PreBoluses.kt:80-101](../../harmonic-bolus/src/main/java/com/harmonichq/bolus/PreBoluses.kt)).

- `belowTarget(q, target)` = `(min(bg, q.target) − Pre-bolus target) × 100 / correctionFactor`, floored, never negative; null without a blood sugar (L84-87).
- `dose(q, target)` = `q.hundredths + belowTarget` (L90). The calculator's amount is taken as it is, with carbs entered as 0, and Below target is added on top.
- `line(q, p, pumpOnBoard)` on Finish = `min(p.belowTarget, max(0, pumpOnBoard + q.onBoard))`; `finishDose` = `q.hundredths − line` (L97-100), so the pre-bolus is credited only as far as the pump's insulin on board still holds it.

This is the situation in #116: at 183 mg/dL the amount was the below-target part because the calculator's on-board line cancelled its correction, and changing the entered glucose changed nothing because the calculator's net was already zero.

## Options for Harmonic

**A. Do nothing; show COB beside the Quote.** Code: `Oref0Suggestion.cob`/`eventualBg` surfaced in the Bolus panel as read-only context. Data: the latest oref0 answer, which already exists. Checks needed: none for a number nobody doses from, but it must be dated (the Suggestion is up to one reading old) and hidden when oref0 returns an error or the history is stale (the same pauses `docs/oref0.md` lists).

**B. Add an oref0-derived adjustment to the Quote's on-board line.** Code: a new function beside `Quote.of` that reduces the calculator's on-board subtraction by the insulin oref0 attributes to remaining COB (`COB / carb ratio`, the shape AndroidAPS and Trio add), then `PreBoluses.line`/`dose` read the adjusted Quote. Data: `mealCOB`, carb ratio and the Quote. Checks the surveyed projects use that this would need: floor at zero, max bolus (pump's), max IOB (Trio), a glucose floor (Trio: current and `minPredBG` below 54 gives zero; Loop: forecast below the suspend threshold), and a stale-data refusal (Trio's stale-loop check; Harmonic's Suggestion pauses). Also `maxCOB` (Trio, oref0). Note this is a second implementation of dose arithmetic next to the pump's calculator; the `BolusQuotes` doc says there is "never a second copy of the dose math", so this option changes that rule.

**C. Dose from an oref0 forecast, Loop-style.** Code: a new quote path using `predBGs` (IOB and COB curves) and `insulinReq` instead of the pump's calculator for the correction part. Data: oref0's `eventualBG`, `minPredBG`-driven `insulinReq`, `predBGs`. Checks: oref0's own (`max_iob` cut, `maxBolus` basal-minute cap for SMB sizing at determine-basal.js:1076-1100 do not apply to a manual amount and would need replacing), plus Loop's suspend-threshold refusal and `maxBolus` clamp. This depends the most on COB quality, since the COB curve's remaining-carb term and the UAM path both feed `minPredBG`; oref0 expects to control basal ([docs/oref0.md](../oref0.md)), and Control-IQ does, so its forecasts assume a temp basal response that will not happen.

**D. Leave the amount with the pump's calculator; add only a guard that explains the cancel.** Code: a notice in the recap when the calculator's `onBoard` line is non-zero and oref0's COB is positive ("IOB offsets the correction; COB remaining: X g"). Data: Quote, `cob`. Checks: none beyond A's.

Common to B and C: a test against recorded history showing the adjusted amount never exceeds the pump calculator's own amount plus a bound, and a record in `runs.jsonl`-style logging of the oref0 answer used.

## Open questions

1. Which calculator is authoritative when they disagree: the pump's (the pump still validates and delivers) or oref0's? B and C let Harmonic send more than the pump's calculator would offer; D and A do not.
2. Is `maxCOB` 120 g and `min_5m_carbimpact` 8 appropriate for Harmonic's carb-entry habits? The vendored defaults are oref0's; Harmonic sets neither.
3. How good is oref0 COB on this pump's data? Not measured here. A replay of `Oref0History` over recorded days comparing `mealCOB` with logged carbs would answer it (the `harmonic-db-fetch` flow exists for that).
4. Control-IQ's automatic boluses count as insulin in `bgi` but have no carb counterpart; the effect on inferred absorption is unmeasured.
5. Does Loop-style netting need the full forecast for Harmonic, or is AndroidAPS/Trio-style `COB/ratio − IOB` enough? The forecast approach carries the basal-response mismatch in option C.
6. What glucose floor and stale-data window should apply? The surveyed values (Trio 54 mg/dL, 15 min loop age) are theirs; Harmonic's Suggestions pauses ([docs/oref0.md](../oref0.md)) are the nearest existing local rule.
7. The issue asks for a recommendation of one approach or "none is safe enough". This note surveys code and does not make that call.
