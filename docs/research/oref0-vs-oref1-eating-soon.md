# oref0 vs oref1, and eating soon, on paper

Researched 2026-12-18 against oref0 v0.7.1, the build Harmonic vendors unmodified
(`docs/oref0.md`), and the diyps.org eating-soon and oref1 posts. This is documentation
only. It describes the algorithms, Harmonic's Pre-bolus to target as built, and a paper
sketch of the two together. It does not plan any change to the app.

## Answer

- oref1 is oref0's math plus four things:
  - super microboluses (SMB): half of insulinReq at most, every 3 minutes, paired with a zero or low temp basal;
  - UAM, an unannounced-meal forecast built from deviations;
  - a blend of four forecast curves with minimum guards;
  - carbsReq.

  All of it ships in the oref0 repo's v0.7.1 tag as profile flags. Harmonic's advisor already runs that tag.
- Harmonic's Pre-bolus to target is a single dose: the calculator's correction plus `(min(BG, pump target) − 80) / CF`. That is the 2015 diyps eating-soon formula. The pre-bolus lapses after 30 minutes, is netted out at Finish, and pauses suggestions while it is pending.
- oref1 under an eating-soon temp target computes the same quantity, `(BG − 80)/ISF − IOB`. It gets there every 5 minutes in metered halves, against a fresh forecast, with guards the one-shot dose does not have.
- The one guard oref1 relies on that Harmonic cannot have is the paired zero or low temp basal. The t:slim X2 takes no temp rate over Bluetooth (`docs/research/pumpx2-controls.md`).

**Source legend.** All paths are relative to this repo.
- `DB` = `harmonic-oref/src/main/resources/oref0/lib/determine-basal/determine-basal.js`.
- `profile/index.js`, `basal-set-temp.js`, `meal/total.js` and `cob.js` sit under `harmonic-oref/src/main/resources/oref0/lib/`.

Five lines were checked against `raw.githubusercontent.com/openaps/oref0/v0.7.1/...` and match word for word:
- the microBolus formula (DB:1100);
- the threshold formula (DB:329);
- the `enableSMB_with_temptarget` test (DB:103);
- `min_5m_carbimpact` (profile/index.js:35);
- `bolus_increment` (profile/index.js:60).

Nothing here cites oref0's master branch.

---

## Part 1 — oref0 vs oref1

### 1.0 Where oref1 lives

- The [oref1 post](https://diyps.org/2017/04/30/introducing-oref1-and-super-microboluses-smb-and-what-it-means-compared-to-oref0-the-original-openaps-algorithm/) calls oref1 "a set of advanced algorithm features". They break oref0's rule that "ONLY setting temporary basal rates was a big safety constraint", and the post says only advanced users should turn them on.
- In the code, oref1 is profile flags inside oref0's `determine-basal.js`, not a separate file:
  - `enableUAM` defaults to `true` (profile/index.js:40);
  - `enableSMB_with_COB`, `_with_temptarget`, `_always` and `_after_carbs` default to `false` (profile/index.js:42-52).
- The [OpenAPS oref1 docs](https://openaps.readthedocs.io/en/latest/docs/Customize-Iterate/oref1.html) give two versions:
  - 0.5.1 is the minimum SMB-aware version for multi-rig setups;
  - 0.6.0 turns SMB on through preferences.

  No primary source dates each feature on its own.

### 1.1 The oref0 baseline

| Item | Formula / rule | Source |
|---|---|---|
| Deltas | `minDelta = min(delta, short_avgdelta)`; `minAvgDelta = min(short_avgdelta, long_avgdelta)`; `maxDelta = max(all three)` | DB:164-166 |
| Target | `target_bg = (min_bg+max_bg)/2` | DB:242-247 |
| Low threshold | `threshold = min_bg − 0.5·(min_bg − 40)`: 90→65, 100→70, 110→75, **80→60** | DB:329 |
| BGI | `bgi = −activity·sens·5` | DB:398 |
| Deviation (30-min projection) | `6·(minDelta − bgi)`; if negative, minAvgDelta; if still negative, long_avgdelta | DB:400-408 |
| naive eventualBG | `bg − iob·sens` (with min(sens, profile.sens) when IOB < 0) | DB:411-415 |
| eventualBG | `naive_eventualBG + deviation` | DB:417 |
| expectedDelta | `bgi + (target − eventualBG)/24` | DB:31-36, 423 |
| Low eventual branch | `insulinReq = 2·min(0,(eventualBG−target)/sens)`; `rate = basal + 2·insulinReq`; zero temps up to 120 min | DB:930-1005 |
| High branch | `insulinReq = (min(minPredBG, eventualBG) − target)/sens`, capped at `max_iob − iob`; `rate = basal + 2·insulinReq` (30-min temp) | DB:1058-1067 |
| max_iob | `iob > max_iob` sets only a neutral temp; default `max_iob: 0` | DB:1045-1053; profile/index.js:15 |
| Max-basal multipliers | `maxSafeBasal = min(max_basal, 3·max_daily_basal, 4·current_basal)` | basal-set-temp.js:10-16; profile/index.js:16-17 |
| CGM error / flat guards | bg ≤10, 38, noise ≥3, data >12 min old, or flat data: cancel high temps, shorten zero temps | DB:174-221 |
| Temp-target sensitivity | `ratio = c/(c + target − 100)`, `c = half_basal_exercise_target − 100` (default 60), capped at autosens_max 1.2. It scales basal, and ISF only when autosens_data is passed. | DB:251-290, 336-347 |
| Autosens target shift | skipped while a temp target is set | DB:294-311 |

### 1.2 The four forecast curves

Each curve has 48 steps of 5 minutes (4 h) and is clamped to 39–401 (DB:613-616, 650-652).

**IOBpredBG** (DB:580-581):
- Each step adds `predBGI + predDev`.
- `predDev = ci·(1 − min(1, n/12))`, so the current deviation fades to zero over 60 minutes.

**ZTpredBG** (DB:583):
- Each step adds `predZTBGI`: the insulin effect if a zero temp started now.
- It carries no deviation.

**COBpredBG** (DB:596):
- Each step adds `predBGI + min(0,predDev) + predCI + remainingCI`.
- `ci = minDelta − bgi`, capped at 30 g/h × CSF, with `CSF = sens/CR` (DB:470, 477, 480-486).
- `predCI` decays linearly over `cid` (DB:545, 586).
- Carbs not yet seen absorbing are spread over a /\ triangle across `remainingCATime` (DB:487-527, 590-591):
  - the time is at least 3 h, or COB / 20 g/h if longer, plus 1.5 × the hours since the last carbs;
  - the amount is capped at 90 g.

**UAMpredBG** (DB:599-610, 535):
- Each step adds `predBGI + min(0,predDev) + predUCI`.
- `predUCI = min(max(0, uci + n·slopeFromDeviations), max(0, uci·(1 − n/36)))`.
- `slopeFromDeviations = min(slopeFromMaxDeviation, −slopeFromMinDeviation/3)`.
- In words: the current rise fades at the rate deviations have been falling, and it is gone within 3 h at most.

**How the curves are combined** (DB:625-802):
- `eventualBG = max(eventualBG, last COBpred, last UAMpred)` (DB:679, 693).
- The running minima start at different times:
  - minIOBPredBG and minCOBPredBG start after 90 minutes;
  - minUAMPredBG starts after 60 minutes;
  - the guard minima start at once.
- `avgPredBG` is a blend weighted by `fractionCarbsLeft = COB/carbs` when there are both carbs and UAM; otherwise it is an average with IOBpred. It is floored at `minZTGuardBG` (DB:709-726).
- `minGuardBG` (DB:729-740) is one of:
  - `fractionCarbsLeft·minCOBGuard + (1−fractionCarbsLeft)·minUAMGuard`;
  - the UAM guard alone;
  - the IOB guard alone.
- `minZTUAMPredBG` pulls minUAMPredBG toward the zero-temp line when that line is below threshold or below target (DB:743-760).
- `minPredBG` (DB:762-786, 800-802):
  - with carbs, `max(minIOB, minCOB, blendedMinPredBG)`;
  - with UAM only, `max(minIOB, minZTUAM)`;
  - either way it is capped at avgPredBG;
  - when `maxCOBPredBG > bg`, minPredBG is held at or below maxCOBPredBG.

### 1.3 COB inferred from deviations

| Rule | Source |
|---|---|
| Carbs from the last 6 h count | meal/total.js:48-52 |
| Per reading, `deviation = delta − bgi` | cob.js:151-155 |
| Per reading, `ci = max(deviation, currentDeviation/2, min_5m_carbimpact)` | cob.js:190 |
| Per reading, `absorbed = ci·CR/sens`, summed | cob.js:191-194 |
| min_5m_carbimpact defaults to 8 mg/dL per 5 min (the comment at cob.js:189 saying "3 by default" is stale) | profile/index.js:35 |
| COB is capped at maxCOB 120 | meal/total.js:107-112; profile/index.js:31 |
| COB is zeroed when deviation data is missing ("zombie-carb safety") | meal/total.js:114-124 |

Failure modes:
- Absorption never runs slower than min_5m_carbimpact, so COB decays even when the carbs are not absorbing.
- Any rise from something other than carbs is counted as absorption.

### 1.4 When SMB is allowed (`enable_smb`, DB:51-126)

The checks run in this order:
1. `!microBolusAllowed` turns SMB off.
2. A high temp target (`temptargetSet && target_bg > 100`) turns it off, unless `allowSMB_with_high_temptarget`.
3. Bolus Wizard use within 6 h turns it off, unless `A52_risk_enable`.
4. Any one of these turns it on:
   - `enableSMB_always`;
   - `enableSMB_with_COB` while COB > 0;
   - `enableSMB_after_carbs` within 6 h of carbs;
   - **`enableSMB_with_temptarget` while `temptargetSet && target_bg < 100`**;
   - `enableSMB_high_bg` (110 by default).

The 100 is an absolute number, not relative to the scheduled target (DB:63, 103). The [OpenAPS preferences page](https://openaps.readthedocs.io/en/latest/docs/While%20You%20Wait%20For%20Gear/preferences-and-safety-settings.html) describes `enableSMB_with_temptarget` as SMB "with eating soon / low temp targets". It calls 80 "the typical eating soon target".

Three later blocks:
- `minGuardBG < threshold` turns SMB off (DB:862-866).
- `maxDelta > 0.2·bg` turns SMB off; it targets calibration jumps (DB:867-880).
- An SMB is given only when `bg > threshold` (DB:1076).

### 1.5 SMB sizing and the zero-temp pairing (DB:1076-1158)

- `mealInsulinReq = COB/CR`.
- `maxBolus` uses `current_basal·maxUAMSMBBasalMinutes/60` when `iob > mealInsulinReq && iob > 0`. Otherwise it uses `current_basal·maxSMBBasalMinutes/60`. Both minute settings default to 30.
- **`microBolus = floor(min(insulinReq/2, maxBolus)/bolus_increment)·bolus_increment`** (DB:1097-1100). bolus_increment defaults to 0.1 (profile/index.js:60). insulinReq is already capped at `max_iob − iob` (DB:1060-1063).
- The paired temp:
  - `worstCaseInsulinReq = (target − (naive_eventualBG + minIOBPredBG)/2)/sens`;
  - `durationReq = 60·worstCaseInsulinReq/current_basal`;
  - 30 minutes or more: round to 30, cap at 60, and set a zero temp;
  - under 30 minutes: a 30-minute low temp at `basal·durationReq/30` (DB:1101-1122).
- SMBs are spaced at least `SMBInterval` apart: default 3 minutes, range 1–10 (DB:1132-1150).
- **The 2017 post disagrees with the code on the fraction.** The post says SMBs are "limited to 1/3 of the insulin known to be required". v0.7.1 uses **1/2**. The post explains the paired zero temp as making sure delivery "is zero when BG levels start to drop", so the SMB is basal "borrowed" early, not extra insulin.

### 1.6 Low-glucose block and carbsReq

**Predictive low suspend** (DB:907-921):
- It runs when `bg < threshold || minGuardBG < threshold`.
- It sets a zero temp of `60·(target − minGuardBG)/sens/current_basal`, rounded to 30 and held between 30 and 120 minutes.
- It is skipped when IOB is very negative and BG is rising faster than expected (DB:908).

**carbsReq** (DB:820-903):
- `bgUndershoot = threshold − naive_eventualBG`, or minGuardBG when it is below 40.
- `zeroTempEffect = current_basal·sens·minutesAboveThreshold/60`.
- `carbsReq = (bgUndershoot − zeroTempEffect)/CSF − max(0, COB − 0.25·carbs)`.
- It is reported only if it is at least carbsReqThreshold (1 g) **and** `minutesAboveThreshold ≤ 45`.

### 1.7 Known failure modes

- UAM reacts to any rise, "meals, adrenaline, or other factors" ([oref1 docs](https://openaps.readthedocs.io/en/latest/docs/Customize-Iterate/oref1.html)).
- The oref1 docs set these prerequisites:
  - more than 2 weeks of oref0 looping first;
  - autotune run first;
  - basal above 0.5 U/h;
  - one SMB option turned on at a time;
  - no Bolus Wizard use, since it conflicts with SMB.

  The docs also say SMB is disabled below 0.3 U/h basal. That check was not found in v0.7.1's determine-basal.js.
- The docs say insulinReq is information, not a dose to give in full.
- profile/index.js:44-55 warns against `enableSMB_always` and `_after_carbs` with noisy CGMs.
- A low temp target also lowers `threshold`: a target of 80 puts it at 60 (DB:329). The low block, SMB's `bg > threshold` gate and carbsReq all sit lower as a result. Theory: this is the main extra low risk of eating soon under oref1.

### 1.8 Later evolutions, to place them

- **Autosens.** In v0.7.1 it is a ratio input that scales basal, ISF and, optionally, targets (DB:278-311).
- **AndroidAPS Dynamic ISF.** It uses `ISF = 1800/((TDD·AdjustFactor)·ln(BG/insulinDivisor + 1))` in place of the profile ISF ([AAPS docs](https://androidaps.readthedocs.io/en/latest/DailyLifeWithAaps/DynamicISF.html)).
- **Trio.** "an open source automated insulin delivery (OS-AID) system for iOS based on the OpenAPS algorithm", descended from FreeAPS X and iAPS ([README](https://github.com/nightscout/Trio)). Its docs site, docs.diy-trio.org, served a spam page on 2026-12-18 and was not used.

### 1.9 The UAM post

The [2017-05-08 UAM post](https://diyps.org/2017/05/08/choose-one-what-would-you-give-up-if-you-could-with-openaps-maybe-you-can-oref1-includes-unannounced-meals-or-uam/) explains where UAM came from.

**"Floating carbs."** UAM began as a floating amount of carbs that oref could decay and dose against once it saw a fast rise. It does "not dos[e] extra insulin if BG is not rising".
- In v0.7.1 this is the UAM curve: `uci = minDelta − bgi` (DB:471), decaying as described in 1.2.
- Theory: "not dosing if BG is not rising" corresponds to `predUCI` being clamped at 0.

**Three ways to handle a meal**, each turning on a different SMB condition:
- **Bolus for it.** This triggers "floating carb UAM with SMB".
- **Enter a rough carb count.** This triggers "Eating Now SMB", which maps to `enableSMB_with_COB` and `_after_carbs` (DB:82-93).
- **Do nothing.** The results "won't be as good", but oref1 handles it "gracefully". That rests on:
  - UAM inside minPredBG (DB:780-782);
  - the `maxUAMSMBBasalMinutes` cap (DB:1083-1091);
  - the low-glucose block.

  It produces SMBs only if some enable condition holds: `_always`, a low temp target, or `_high_bg`.

**Eating Soon.** The post says Eating Soon "triggers SMB", which is `enableSMB_with_temptarget` (DB:103). It says a low-carb meal can work "with just an Eating Soon mode".

**Claims and caveats:**
- It claims "a solid 4 out of 5" on the goals of 80%+ time in range and no hypoglycemia, with no data shown.
- It says Fiasp alone is "probably not fast enough" for a high-carb diet without meal announcement.
- It advises tuning settings before turning on oref1.

---

## Part 2 — Harmonic's Pre-bolus to target today

**Purpose.** "Phone only, for about 15 minutes before eating: dose the correction early down to a low target, then at the meal deliver the rest." The pre-bolus and its Finish together equal a bolus at the meal with no pre-bolus (`docs/design/harmonic-app.md:133`).

**Dose:**
- `Below target = (min(BG, pump target) − pre-bolus target) ÷ CF`, rounded down to 0.01 U. It is null with no BG and never below 0 (harmonic-app.md:134; `harmonic-bolus/.../PreBoluses.kt:84-87`).
- `Pre-bolus = the calculator's quote with carbs 0 + Below target` (PreBoluses.kt:90).
- Under 0.05 U, the panel offers no Next (harmonic-app.md:135).

**Target.** Settings → Pre-bolus target defaults to 80 mg/dL and accepts 70–180. A per-bolus override is not remembered (harmonic-app.md:99, 100, 141).

**Lifetime** (harmonic-app.md:100, 136-137; PreBoluses.kt:12, 76-77):
- A pre-bolus is pending from Sent to pump.
- It ends in one of three ways:
  - Finish is delivered;
  - X is tapped, with 10 s to Undo;
  - 30 minutes pass after Sent with no tap, and it lapses silently.
- Undo keeps the original 30-minute clock.

**Finish** (PreBoluses.kt:97, 100; harmonic-app.md:138):
- `Pre-bolus line = min(Below target, max(0, pump IOB + quote.onBoard))`.
- `Finish = max(0, quote − line)`.
- `onBoard` is the calculator's IOB deduction, which is zero or less (`BolusQuotes.kt:24-26`). The line therefore takes Below target off only as far as the calculator left it.

**Watch.** The watch only shows the phone's numbers ([`harmonichq/garmin` `docs/system-spec.md`](https://github.com/harmonichq/garmin/blob/main/docs/system-spec.md), the pre-bolus messages and the rules under "Pre-bolus"):
- A pre-bolus quote with no reading, or one over 30 minutes old, gets no answer.
- A Finish that names a pre-bolus no longer waiting is sent as a plain bolus.

**Pause:**
- While a pre-bolus is pending, no suggestion shows, and a live one ends when the pre-bolus is sent (harmonic-app.md:110, 139; `onStarted` at PreBoluses.kt:44-45, 62-64).
- Carbs needed inherits the same pause (harmonic-app.md:124).
- The pause is missing from the "Nothing is suggested while" list in `docs/oref0.md`. It is recorded only in harmonic-app.md and PreBoluses.kt.

**How the advisor's oref0 sees it** (`docs/oref0.md`):
- The advisor has no temp target: "Tandem has none that Harmonic reads".
- `min_bg = max_bg` = the pump target.
- A pre-bolus reaches oref0's history as an ordinary bolus.

---

## Part 3 — Eating soon and oref1, on paper

### 3.1 Every technique in the posts

The [2016 post](https://diyps.org/2016/07/11/picture-this-how-to-do-eating-soon-mode/) is two pictures and a footnote. It points to the [2015 post](https://diyps.org/2015/03/26/how-to-do-eating-soon-mode-diyps-lessons-learned/) for "the full calculation". The 2017 oref1 post does not mention eating soon, temp targets or UAM.

| # | Technique (source) | How oref does it | Harmonic today |
|---|---|---|---|
| 1 | **Target lowered to 80.** The extra dose is `(TargetBG−80)/ISF` after you have "already corrected to your normal target" (2016 footnote). Looping users "can set an eating soon temp target of 80" (2015). | A temp target sets min_bg = max_bg = 80 (DB:242-247). Forecasts are measured against 80 (DB:1058), and the threshold drops to 60 (DB:329). | Pre-bolus target defaults to 80, and Below target uses the same formula from min(BG, pump target). |
| 2 | **Timing.** Get insulin activity going "1 hour before the meal", against a pre-bolus "15 minutes before a meal" (2016 captions). Use it "if you'll eat within the next hour" (2015). | The temp target lasts as long as the user sets it. oref re-plans every 5 minutes. | "About 15 minutes before eating". It lapses at **30 minutes**. |
| 3 | **Correction and pre-dose stack.** If you have already corrected to 100, add only the extra from 100 to 80 (2015). | One insulinReq against the lowered target covers both parts. | Two terms: the calculator's correction to the pump target, plus Below target from that target to 80. |
| 4 | **At the meal, the usual bolus minus the early dose** (4.5 − 1 = 3.5 U). Consider holding back "the last unit or two… until after you see BGs rise" (2015). | No subtraction is needed: IOB enters insulinReq (DB:1058-1063) and COBpred (DB:596). SMB "front-shifts" the rest (oref1 docs). | Finish takes off Below target as far as the calculator left it. There is no hold-back. |
| 5 | **Curve shape.** A "minimal" spike (2016). It "won't always completely eliminate a spike, but it will provide a flattening effect" (2015). | Not a code claim. Theory: SMB plus zero temp aims at the same front-loading with no net extra insulin, basal "borrowed" (2017). | No curve claim; only equal totals. |
| 6 | **Starting high.** Do eating soon anyway, perhaps smaller, with 2–4 g of carbs if a drop is a worry (2015). | A high BG raises insulinReq. SMB caps (half of insulinReq, maxBolus) and the maxDelta guard still apply (DB:869-880). | Below target starts from **min(BG, pump target)**, so a high start adds at most (pump target − 80)/CF. The calculator's correction covers the rest. |
| 7 | **Lows rare.** BG rarely reaches 80 before carbs. Add carbs if a low is coming, and count IOB to avoid stacking (2015). | minGuardBG below threshold turns SMB off and sets a zero temp; carbsReq; max_iob (DB:862-921, 1045). | The calculator's IOB handling, the 30-minute lapse, and suggestions paused. |
| 8 | **Eating soon alone for a low-carb meal** (2017 UAM post). | A low temp target turns SMB on, and UAM covers the rise with no carb entry. | No equivalent. The pre-bolus lapses at 30 minutes, and suggestions pause while it is pending. |

### 3.2 How a low temp target changes oref's math

The example assumes a scheduled target of 110, a temp target of 80, ISF 40, basal 1.0, and `low_temptarget_lowers_sensitivity` on.

1. **SMB enable.** 80 < 100, so `enableSMB_with_temptarget` turns SMB on (DB:103).
2. **Threshold.** It drops from 75 to 60 (DB:329).
3. **Sensitivity.** `ratio = 60/(60 + 80 − 100) = 1.5`, capped at 1.2 (DB:264-276). Basal becomes 1.2 (DB:283). `sens = 33.3` when autosens_data is passed (DB:338-340), and CSF follows it (DB:477).
4. **insulinReq at BG 120, flat, IOB 0.** It is `(120 − 80)/33.3 = 1.2 U`. Against the normal target it would be `(120 − 110)/40 = 0.25 U` (DB:1058).
5. **First SMB.** `maxBolus = 1.0·30/60 = 0.5`, from the unadjusted basal (DB:1094). `microBolus = floor(min(0.6, 0.5)/0.05)·0.05 = 0.5 U`, at Harmonic's 0.05 step (DB:1100).
6. **Paired temp.** While BG is above 80 and IOB is low, `worstCaseInsulinReq` is negative. No zero temp is paired, and the high-temp path runs instead (DB:1101-1122, 1162-1187).
7. **Convergence.** Theory: with flat BG and no carbs, total insulin tends toward the 2015 formula `(BG − 80)/ISF`. It arrives in halves at least 3 minutes apart rather than at once.

### 3.3 Design sketch: eating soon with oref1

**Phase A, from T−60 to T−15: eating soon is on.**
- Inputs: BG, IOB, ISF, basal, the normal target T_n, the eating-soon target T_es (80), max_iob and bolus_increment.
- Every 5 minutes:
  - `target = T_es` and `threshold = T_es − 0.5·(T_es − 40)`;
  - forecast IOBpred, ZTpred and UAMpred (there are no carbs yet);
  - `insulinReq = clamp((min(minPredBG, eventualBG) − T_es)/sens, ≤ max_iob − IOB)`;
  - if `bg > threshold`, `minGuardBG ≥ threshold` and `maxDelta ≤ 0.2·bg`, give `SMB = floor(min(insulinReq/2, basal·30/60)/inc)·inc`, at least 3 minutes after the last bolus;
  - otherwise give no SMB and set a zero temp of `60·(T_es − minGuardBG)/sens/basal`, for 30–120 minutes.
- At steady state, the total is about `(BG − T_es)/ISF − IOB`. That is the quantity Harmonic's pre-bolus delivers at once (the calculator's correction plus Below target), here reached in steps against a fresh forecast each time.
- The 2015 one-shot head start is optional:
  - give `(min(BG, T_n) − T_es)/ISF` up front, as Harmonic does;
  - the loop then tops up only what the forecast still asks for, since IOB is subtracted.

**Phase B, at T0: the meal is logged with C grams.**
- `Meal bolus = C/CR − min(early dose, IOB not already netted)`. This is Harmonic's Finish rule, and the 2015 "minus the early dose".
- The 2015 hold-back of "the last unit or two" becomes SMB delivering the tail:
  - while `IOB ≤ COB/CR`, each SMB is capped at `basal·maxSMBBasalMinutes/60`;
  - once IOB covers COB, the cap is `basal·maxUAMSMBBasalMinutes/60` (DB:1078-1095).
- The target returns to T_n at the meal or soon after. Theory: holding 80 through the meal's tail keeps the threshold at 60 and inflates insulinReq while carbs absorb.

**Phase B′, eating soon with no carbs logged.** This is the UAM post's low-carb path:
- Phase A runs as written.
- Nothing is entered at the meal.
- SMBs sized by UAM are each capped at `basal·maxUAMSMBBasalMinutes/60`, and at half of insulinReq.

The post ranks the meal paths: a bolus first, then a rough carb count, then nothing.

**Phase C, after the meal:**
- UAMpred catches any rise beyond the logged carbs.
- minPredBG is capped by maxCOBPredBG and pulled toward the zero-temp line (DB:743-802).
- carbsReq is raised when the forecast crosses the threshold within 45 minutes (DB:887-903).

**Starting high:**
- Keep the early-dose term at or below `(T_n − T_es)/ISF`. Harmonic's `min(BG, target)` already does this, and the correction comes from the normal path.
- Let SMB's caps meter the rest.

**Guards the sketch inherits:**
- max_iob, maxBolus and SMBInterval;
- minGuardBG against threshold;
- the maxDelta guard;
- the CGM age and noise guards (DB:174-221);
- a timeout: about 60 minutes in the 2016 post, 30 minutes in Harmonic.

**The guard a bolus-only system lacks** is the paired zero or low temp. The t:slim X2 accepts no temp rate over Bluetooth (`docs/research/pumpx2-controls.md`), and `docs/oref0.md` already notes that the advisor's SMB sizing "assumes a low temp would follow". Theory: without that temp, the 2017 post's "borrow from basal" accounting does not hold. The SMB total becomes extra insulin rather than insulin moved earlier.

## Sources

- https://diyps.org/2016/07/11/picture-this-how-to-do-eating-soon-mode/
- https://diyps.org/2015/03/26/how-to-do-eating-soon-mode-diyps-lessons-learned/
- https://diyps.org/2017/05/08/choose-one-what-would-you-give-up-if-you-could-with-openaps-maybe-you-can-oref1-includes-unannounced-meals-or-uam/
- https://diyps.org/2017/04/30/introducing-oref1-and-super-microboluses-smb-and-what-it-means-compared-to-oref0-the-original-openaps-algorithm/
- https://openaps.readthedocs.io/en/latest/docs/Customize-Iterate/oref1.html
- https://openaps.readthedocs.io/en/latest/docs/While%20You%20Wait%20For%20Gear/preferences-and-safety-settings.html
- https://raw.githubusercontent.com/openaps/oref0/v0.7.1/lib/determine-basal/determine-basal.js
- https://androidaps.readthedocs.io/en/latest/DailyLifeWithAaps/DynamicISF.html
- https://github.com/nightscout/Trio
- This repo: `harmonic-oref/src/main/resources/oref0/`, `docs/oref0.md`, `docs/design/harmonic-app.md`, `harmonic-bolus/src/main/java/com/harmonichq/bolus/PreBoluses.kt` and `BolusQuotes.kt`, `docs/research/pumpx2-controls.md`
