# Carbs on board and recommended-bolus code: a source survey

Issue #116. An engineering note on what the code does. It gives no dosing guidance. Read at
Harmonic `origin/main` 3c44beb5 (#118, which lets him type the dose, #117); paths below are relative to it unless a link names a commit.

## Summary

**Recommendation: a bounded B is the target. Gate it on a replay of oref0's COB against recorded history, ship D while that runs, and never build C** (see Recommendation). B is the netting #116 asks for: count only the insulin on board beyond what the remaining carbs need, and take nothing beyond the calculator's own On board line. Until the replay shows oref0's COB holds up on this pump's data, the recap shows that COB, dated, and #117's typed amount stays the way to act on it. Connor revoked the rule against a second dose calculation on 2026-12-18, so the replay is the only gate.

oref0, as vendored, already computes carbs on board (COB) on every Suggestion. Harmonic shows its SMB, `insulinReq`, `eventualBG` and `carbsReq`; COB is only written to the Suggestions log record (`HarmonicSuggestions.kt` L349, L407), and nothing in the Bolus panel or Pre-bolus reads it. Loop doses from a predicted-glucose curve that includes carb absorption, AndroidAPS adds `COB / carb ratio` as its own line, and Trio adds `(COB + entered carbs) / carb ratio` and subtracts IOB. All three clamp to a max bolus, and Loop and Trio refuse or zero the dose below a glucose floor. Harmonic's amount is the pump calculator's `Quote` (carbs + correction + on-board line, floored to a hundredth), with Pre-bolus's below-target part added and, since #117, his typed amount shown as an Adjusted line; none of it sees COB.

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

**What reaches the app.** `Oref0Suggestion` exposes `cob`, `iob`, `insulinReq`, `eventualBg`, the four forecast curves and `smbUnits` ([Oref0Suggestion.kt:6-34](../../harmonic-oref/src/main/java/com/harmonichq/oref/Oref0Suggestion.kt)); `Oref0.read` fills `cob` from `COB` or `meal.mealCOB` ([Oref0.kt:75-100](../../harmonic-oref/src/main/java/com/harmonichq/oref/Oref0.kt)). The class doc says it is advice only and nothing in it is ever sent to the pump.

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
- `line(q, p, pumpOnBoard)` on Finish = `min(p.belowTarget, max(0, pumpOnBoard + q.onBoard))`; `finishDose` = `max(0, q.hundredths − line)` (L97-100), so the pre-bolus is credited only as far as the pump's insulin on board still holds it.

This is the situation in #116: at 183 mg/dL the amount was the below-target part because the calculator's on-board line cancelled its correction, and changing the entered glucose changed nothing because the calculator's net was already zero.

**Typed amount** (#117, design note 2026-12-18). The dose box starts at the calculator's dose; what he types replaces it, and the recap's Adjusted line (`NowPanels.kt` `recapAdjusted`) is the typed amount less the calculator's, so the lines still add up to what is sent. Next is offered from 0.05 U with no carbs. The pump's own max bolus is the only limit.

## Options for Harmonic

**A. Do nothing; show COB beside the Quote.** Code: `Oref0Suggestion.cob`/`eventualBg` surfaced in the Bolus panel as read-only context. Data: the latest oref0 answer, which already exists. Checks needed: none for a number nobody doses from, but it must be dated (the Suggestion is up to one reading old) and hidden when oref0 returns an error or the history is stale (the Suggested boluses section's "None while" in `docs/design/harmonic-app.md`).

**B. Add an oref0-derived adjustment to the Quote's on-board line.** Code: a new function beside `Quote.of` that reduces the calculator's on-board subtraction by the insulin oref0 attributes to remaining COB (`COB / carb ratio`, the shape AndroidAPS and Trio add), then `PreBoluses.line`/`dose` read the adjusted Quote. Data: `mealCOB`, carb ratio and the Quote. Checks the surveyed projects use that this would need: floor at zero, max bolus (pump's), max IOB (Trio), a glucose floor (Trio: current and `minPredBG` below 54 gives zero, and `Oref0Suggestion` does not carry `minPredBG` today; Loop: forecast below the suspend threshold), and a stale-data refusal (Trio's stale-loop check; Harmonic's Suggestion pauses). Also `maxCOB` (Trio, oref0). This is a second dose calculation beside the pump's; Connor revoked the rule against that on 2026-12-18, and a separate PR amends the lock and the `BolusQuotes` doc.

**C. Dose from an oref0 forecast, Loop-style.** Code: a new quote path using `predBGs` (IOB and COB curves) and `insulinReq` instead of the pump's calculator for the correction part. Data: oref0's `eventualBG`, `minPredBG`-driven `insulinReq`, `predBGs`. Checks: oref0's own (`max_iob` cut, `maxBolus` basal-minute cap for SMB sizing at determine-basal.js:1076-1100 do not apply to a manual amount and would need replacing), plus Loop's suspend-threshold refusal and `maxBolus` clamp. This depends the most on COB quality, since the COB curve's remaining-carb term and the UAM path both feed `minPredBG`; oref0 expects to control basal ([docs/oref0.md](../oref0.md)), and Control-IQ does, so its forecasts assume a temp basal response that will not happen.

**D. Leave the amount with the pump's calculator; add only a guard that explains the cancel.** Code: a notice in the recap when the calculator's `onBoard` line is non-zero and oref0's COB is positive ("IOB offsets the correction; COB remaining: X g"). Data: Quote, `cob`. Checks: none beyond A's.

Common to B and C: a test against recorded history showing the adjusted amount never exceeds the pump calculator's own amount plus a bound, and a record in `runs.jsonl`-style logging of the oref0 answer used.

## Open questions

1. Which calculator is authoritative when they disagree? See Recommendation: B only takes back part of the calculator's own On board line, so the pump's answer with nothing off for insulin on board stays the ceiling. B and C let Harmonic send more than the pump's calculator would offer; D and A do not.
2. Is `maxCOB` 120 g and `min_5m_carbimpact` 8 appropriate for Harmonic's carb-entry habits? The vendored defaults are oref0's; Harmonic sets neither.
3. How good is oref0 COB on this pump's data? Not measured here. A replay of `Oref0History` over recorded days comparing `mealCOB` with logged carbs would answer it (the `harmonic-db-fetch` flow exists for that).
4. Control-IQ's automatic boluses count as insulin in `bgi` but have no carb counterpart; the effect on inferred absorption is unmeasured.
5. Does Loop-style netting need the full forecast for Harmonic, or is AndroidAPS/Trio-style `COB/ratio − IOB` enough? The forecast approach carries the basal-response mismatch in option C.
6. What glucose floor and stale-data window should apply? The surveyed values (Trio 54 mg/dL, 15 min loop age) are theirs; Harmonic's Suggestions pauses ([docs/oref0.md](../oref0.md)) are the nearest existing local rule.
7. The issue asks for a recommendation of one approach or "none is safe enough": see Recommendation.

## Recommendation

**Stage 1, build now: option D, with A's dating and hiding rules. Stage 2, once the replay below holds up: a bounded B. Never C.** This is a software-design call about what the app computes. It is not dosing guidance.

**Why.**

- B fixes what #116 shows, and its result is bounded by the calculator's answer. It only reduces the calculator's own On board subtraction, so it can never exceed the pump's dose with nothing taken off for insulin on board. Its whole risk is COB being too high: carbs counted as unabsorbed that were absorbed would give back insulin still working. Nobody has measured that on Tandem data. The known distortions are Control-IQ's automatic boluses in `bgi` and the 8 mg/dL/5 min absorption floor.
- #117 already gives him the path #116 lacked. He can type any amount from 0.05 U, with or without carbs, and the Adjusted line records the difference. What he cannot see is why the calculator's correction came to nothing, or how much meal oref0 thinks is still on board. D shows that now, without waiting on the replay, and leaves the number to him.
- C is ruled out on the code, not on taste. oref0's forecasts assume it sets the temp basal, but Control-IQ runs the basal here ([docs/oref0.md](../oref0.md)). C also depends most on COB quality, which nobody has measured.

**What would change (stage 1).**

- `harmonic-oref`: expose the Suggestion's time and its COB, and say whether it is live, to the Bolus panel. Reuse the Suggested boluses' pause rules ("None while") rather than writing a second staleness rule.
- `harmonic-ui` (`NowPanels`, `NowPanelHost` recap): one context row, "Carbs on board", in grams with its age. Show it only when the Quote's `onBoard` is below zero and oref0's `cob` is above zero. It is not one of the lines that add up to the dose, so it must be visually apart from them. This needs a `/ui-craft` round and a lock before it is built. The design note's no-microcopy rule means a row, not a sentence.
- `harmonic-bolus`: no change.

**What it must not do (stage 1).**

- It must not change `Quote`, `Quote.of`, `PreBoluses.dose`, `line` or `finishDose`, or the Adjusted arithmetic.
- It must not prefill, nudge or limit the typed amount.
- It must not print a unit figure derived from COB (for example `COB / carb ratio`) before the replay: that is B shipped without its gate.
- It must not show a COB that is stale or errored, from a disconnected pump, or from an answer older than the reading the Quote used.

**Stage 2 (B).** Code: `harmonic-bolus` gains the adjustment beside `Quote.of`, which `PreBoluses.dose`/`line` read; `harmonic-oref` exposes `minPredBG`; the recap gains its line. Only the calculator's own On board line could be reduced: `onBoard' ∈ [q.onBoard, 0]`. The dose could then never exceed the calculator's answer with insulin on board ignored. It would also need the surveyed projects' checks:

- a floor at 0 and the pump's max bolus (all three);
- `maxCOB` on the COB used (oref0, Trio);
- `max_iob − IOB` (Trio);
- no adjustment below a glucose floor on current BG and `minPredBG` (Trio 54 mg/dL; Loop's suspend threshold), which means exposing `minPredBG` in `Oref0Suggestion`;
- no adjustment when the oref0 answer is stale (Trio's stale loop; Harmonic's pauses).

The adjustment would be its own recap line, so the recap still adds up. Each use would be logged with the oref0 answer it used. The recap's "lines add up" rule holds with B as one more line.

**Measure first: follow-up "Replay oref0 COB against recorded history (#116 follow-up)".** Take a `harmonic-db-fetch` snapshot and run `Oref0History` plus `advise.js` at every recorded bolus over at least 14 days. Report:

1. `mealCOB` against logged carbs and time since the meal, including how often it sits at `maxCOB` or falls to 0 through the zombie guard;
2. how often COB > 0 when the calculator's `onBoard` cancelled the correction, which is how often D's row would show;
3. COB with Control-IQ's automatic boluses left out of `bgi`, to size open question 4;
4. for stage 2 only, the distribution of B's would-be adjustment against the calculator's dose.

Stage 1 does not depend on the replay; stage 2 does. This follow-up is not filed yet.

## Replay (#122)

Aggregates only; no record-level values leave the local snapshot. Vendored oref0 (`advise.js`) run under node over a read-only snapshot of Connor's own history, last 90 days: 445 meal boluses with carbs (all user-entered; none of the automatic ones carry carbs), 429 of them with qualifying post-meal moments.

**Approximations.** (a) Inputs rebuilt in a scratch script following `Oref0History`/`Oref0Inputs`/`advise.js` (12 h window, profile in force at each moment from the captured profile history), not the Kotlin code itself, run on node rather than QuickJS. (b) `max_iob` 0 (it only shapes SMB; COB and IOB are unaffected). (c) The calculator's insulin on board is oref0's IOB, not the pump's figure: at 599 user boluses oref0 minus pump IOB was median 0.11 U (IQR -0.04 to 0.36). (d) The calculator's target and correction factor are the profile's, not the per-bolus values. (e) "B" is `onBoard' = min(0, -IOB + COB/carb ratio)`, amount `max(0, correction + onBoard')`; the pump's max bolus, `max_iob` and `maxCOB` clamps were not applied (maxCOB never bound). (f) Moments are every 5 min from +30 to +240 min, so they are strongly clustered by meal.

**1. COB on logged meals (n=445).** COB/logged carbs at +0 h: median 1.00. At +1, 2, 3, 4, 6 h the median COB is 24, 7, 0, 0, 0 g (IQR upper end 37, 21, 14, 16, 18 g). Time to reach 0: median 135 min (IQR 90-175); 433/445 (97%) reach 0 within 6 h. COB at +0 h was already 0 for 9 (2%). Capped by `maxCOB` 120 g: 0%. Zombie-carb guard fired within 6 h for 44 (10%), within the first hour for 18 (4%). Meals with no other carbs in the next 6 h (n=108): median 120 min to 0, 100% reach 0, COB 0 from +3 h on, while across all meals the 75th percentile is still 14 g at +3 h (theory: that tail is meals stacked on earlier carbs).

**3. Control-IQ automatic boluses.** 218 of 821 boluses in the window (27%). Leaving them out of IOB changes COB by a median of 0 g (IQR 0-0) at +1, 2 and 3 h; time to 0 stays 135 min, reach-0 share 97%, zombie share 10%. Question 4 is answered: no measurable effect on COB.

**2. Moments 30-240 min after a meal, blood sugar above target, calculator correction <= 0:** 12,956 moments from 429 meals; oref0 COB > 0 at 67%.

| | B adds nothing | B adds something |
| --- | --- | --- |
| Moments (meals) | 10,353 (418) | 2,603 (221) |
| Calculator On board, U | median -5.0 (IQR -7.9 to -2.8) | -7.3 (-9.8 to -4.8) |
| B adjusted On board, U | -2.7 (-4.2 to -1.8) | -0.9 (-2.2 to 0.0) |
| B amount, U | 0 | 0.67 (0.30-1.44) |
| BG change over 3 h, mg/dL | -19 (-56 to +20) | -27 (-72 to +18) |
| Above target at +3 h | 79% | 78% |
| Below 70 within 3 h | 12% | 12% |
| He dosed again within 3 h | 62% | 63% |

B adds something at 20% of moments. As a crude upper bound I subtracted B x ISF from what blood sugar did (ignoring that he dosed at ~63% of them): below 70 within 3 h would be 33% (37% when `minPredBG >= 54`, the Trio-style floor, which therefore filters almost nothing), above target at +3 h 60%.

**Reading.** COB behaves plausibly on this pump's data: it decays in about 2 h, reaches 0, never hits `maxCOB`, and automatic boluses do not distort it. The weak spots are the zombie guard (10%) and meals stacked on earlier meals. The risk side: where B would add insulin, blood sugar already falls a median 27 mg/dL in 3 h and 12% of those moments reach <70 with no added dose; the calculator's On board is large there (median -7.3 U) and B gives back most of it. This is observational: it cannot show what an added dose would have done.

**Verdict on B: go with changes.** (1) Cap the give-back well below the full COB/ratio (it returns ~6 U of -7.3 U at the median), tuned by a further replay, and show it as its own recap line, never prefilled. (2) The `minPredBG >= 54` floor is not enough; require a stronger low-glucose guard and test it against these moments. (3) Skip B when the zombie guard fired or COB was 0 at +0 h. (4) Stage 1 (D) stays first. No change needed for Control-IQ boluses.

## Replay 2: oref0's insulin required, and Control-IQ's response (#122)

Aggregates only, from a fresh read-only snapshot of Connor's own history. Part 1 reuses the first replay's last 90 days, 445 meals; part 2 uses the whole snapshot (about 17 months).

**Approximations.** (a) Same scratch rebuild of inputs, run on node, as the first replay, but now with Harmonic's real Suggestions settings: `enableSMB_always`, `enableUAM`, 0.05 U steps, 30 min largest SMB, `max_iob` 10 U (the app default), max basal 4x the largest profile rate. (b) At 4% of moments (484) oref0 returned before computing `insulinReq`; I counted those as 0. (c) The Part 1 selection (blood sugar above the profile target, calculator correction <= 0 with oref0's own IOB), and the counterfactual (observed BG minus `insulinReq` x ISF), keep the first replay's caveats: it ignores that oref0 would re-decide every 5 min, and that he dosed again at ~65% of moments. (d) Part 2 "Control-IQ delivery" is basal rows at the rate that ran plus automatic boluses (option 3/6); a window needs 90% basal coverage. (e) Part 2 matching is by blood sugar (+-10) and 15-min trend (+-0.5 mg/dL/min) only, not time of day, up to 15 random controls each.

**1. oref0's `insulinReq` at the same 12,956 moments (429 meals).**
- `insulinReq` > 0 at 15% of moments (1,965; 353 meals); an SMB `units` > 0 at 13% (1,726). When > 0: `insulinReq` median 0.69 U (IQR 0.28-1.47); SMB median 0.30 U (IQR 0.15-0.30), held down by the 30-min limit.
- Over all moments: `eventualBG` median 96 (IQR 60-134), `minPredBG` median 61 (IQR 22-98) mg/dL.
- Against by-hand B (adds something at 20%): correlation 0.23 (Spearman 0.24); both > 0 at 6% of moments, `insulinReq` only 9%, B only 14%. Where both are > 0 the median `insulinReq` minus B is -0.28 U (correlation 0.26). Over all moments the median difference is 0.00 (both are mostly 0).

| | `insulinReq` > 0 | `insulinReq` = 0 | B adds something (first replay) |
| --- | --- | --- | --- |
| Moments (meals) | 1,965 (353) | 10,991 (426) | 2,603 (221) |
| BG change over 3 h, mg/dL | -25 (-70 to +16) | -20 (-56 to +21) | -27 (-72 to +18) |
| Above target at +3 h | 79% | 79% | 78% |
| Below 70 within 3 h | 8% | 12% | 12% |
| He dosed again within 3 h | 66% | 62% | 63% |
| Crude counterfactual: below 70 / above target at +3 h | 32% / 55% | same as observed | 33% / 60% |

**2. Control-IQ after his manual corrections (no carbs within 2 h either side, no other manual dose within -30/+120 min).** 129 doses (122 matched); median 2.26 U (IQR 1.00-4.00), at a median blood sugar of 222. Delivery = basal plus automatic boluses.

| | All no-carb corrections (n=122) | <= 1 U (n=30) |
| --- | --- | --- |
| Control-IQ, 30 min before, U/h | 1.67 (0.63-2.76) | 1.80 (0.93-2.48) |
| Control-IQ, 2 h after, U/h | 0.72 (0.59-1.06) | 0.70 (0.58-1.12) |
| After minus before, U/h | -0.71 (-1.80 to 0.00) | -0.70 (-1.50 to -0.09) |
| Same, matched moments with no dose, U/h | -0.17 (-0.52 to +0.24) | -0.07 (-0.29 to +0.18) |
| Difference of the two, U/h | -0.56 (-1.81 to +0.15) | -0.55 (-1.28 to -0.16) |
| Held back in 2 h, as a share of the correction | 0.58 (-0.14 to 1.70); pooled 0.60 | 1.59 (0.42-4.24); pooled 2.4 |
| 2 h after vs profile basal, U/h | +0.09 (matched: +0.76) | +0.03 (matched: +0.46) |

Control-IQ held back in 71% of the corrections (87/122; 77% for <= 1 U). After a correction it delivers about the scheduled basal, while at matched moments with no dose it keeps delivering 0.5-0.8 U/h above it.

**Reading.** theory: the offset is mostly Control-IQ stopping its own corrections (it sees the new insulin on board) rather than anything that scales with the dose, which is why the share is > 100% for small doses. It is also partly the blood sugar falling, which matching on starting blood sugar and trend does not remove. Only 129 doses are isolated enough to analyse, and doses are given at high blood sugar, when Control-IQ's pre-dose delivery is unusually high.

**Conclusion.** oref0's `insulinReq` is a better basis than by-hand B for a post-meal number, because it is the only one of the two that separates safer from riskier moments (below 70 within 3 h: 8% where it asks for insulin, 12% elsewhere, while B's moments sit at the 12% baseline), but it is zero 85% of the time, small (0.69 U median) and agrees with B at only 6% of moments, so it is a "nothing, or a small number" guard, not a replacement for the calculator; the crude counterfactual still shows about a third of moments reaching 70 if the full amount were given at once, so show it never prefilled. For the second question, Control-IQ offsets about 0.6 U of each correction within 2 h (median; with wide spread, a quarter of cases near none), and essentially all of a sub-1 U one, so it softens the stacking risk of manual corrections, but not reliably enough to count on in the Bolus panel's number or to change the risk picture on its own.

## Status, 2026-12-18

- The design doc's ban on Harmonic working out a dose of its own beside the pump's calculator was lifted at Connor's request ("Revoke this ban.", #121). Any such dose still needs its own locked design before it is built.
- Since #117, the Bolus panel's amount is typed, so he can act on any of the information above without the app changing the calculator's number.
- No design round has started. Connor paused it to compare the candidate recap line with Suggested boluses. Both read the same oref0 answer at each reading. Suggested boluses comes to him (a card on Now and a notification) with oref0's micro-bolus, which he can deliver with a tap. The candidate line would appear only in the Bolus panel, with oref0's insulin required as a reference he does not send. Replay 2 found both are non-zero at nearly the same moments (13% and 15%), so the line would mostly repeat Suggested boluses. What it would add is the full number rather than the slice, at the moment he boluses himself.
- Open: whether that addition is worth a design round, or whether Suggested boluses already covers it.
