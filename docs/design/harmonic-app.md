# Harmonic phone app — design lock
Status: locked 2026-12-16 (Connor approved the screens one at a time, then delegated the remaining details)
Embodiment: shipped (revise) — the ControlX2 fork is the base; Harmonic's web screens are rebuilt natively
Stack: Kotlin and Jetpack Compose, Material 3 components in Harmonic's colours and Inter; new screens in their own module
Frames: 360 x 780 dp (Samsung S22), dark theme. The pictures are the dark theme; there is no light theme yet.

## Navigation
- Now — live glucose and pump state; the start destination.
- Day — one day.
- Insights — patterns, setting suggestions and changes (the website's Queue and Changes).
- Overview — 14, 30 and 90 days.
- Pump — pump status and pairing.
- Settings — not a tab; an icon in the top app bar.

## Screens
- Now — owns: live Dexcom glucose, insulin on board, the last bolus, the basal rate, starting and canceling a bolus, logging carbs. Not here: pump details and other pump control, which live on Pump; a badge on the Pump tab says something needs him.
- Day — owns: one day's glucose, insulin and carbs, and the Lows and Rises prompts. Not here: logging carbs, which lives on Now.
- Insights — owns: ranked patterns and setting suggestions, snoozed items, the change being watched, previous changes.
- Overview — owns: the 14, 30 and 90 day numbers. Nothing to act on.
- Pump — owns: pump alerts, insulin left, battery, Control-IQ, the active profile, sensor, connection and pairing. Read only: Connor's pump is a t:slim X2, and the app offers it remote bolus and nothing else (`sections/Actions.kt:218`). Not here: bolus, which lives on Now.
- Settings — owns: app settings, accounts, glossary.
- Dexcom — opened from Settings. Owns: signing in to and out of Dexcom, the signed-in account and the last reading's age.
- Tandem Source — opened from Settings (its page is described below). Owns: signing in to and out of Tandem Source, turning uploads on and off, the last upload's time and why the newest one failed.

- Bolus — a panel that slides up over Now, in two steps. Owns: working out and delivering a bolus. Its title and its button name the job.
- Log carbs — a panel that slides up over Now. Owns: recording carbs eaten without a bolus. Its title and its button name the job.

## Bans
- No microcopy: the title, the fields and the button say what a screen does. No sentence explains it, reassures, or says what it will not do.

## Android rules this app follows
Read 2026-12-16 from developer.android.com. Lines marked (ours) are our reading, not a stated rule.
- Three to five equal destinations in a bottom navigation bar; a navigation rail on wide windows. (layout-and-nav-patterns)
- Settings sits in secondary navigation, named "Settings". (patterns/settings)
- One floating action button at a time, for the single most important action. (layout-and-nav-patterns, components/fab)
- A fixed start destination: Now is the last screen before Back leaves the app. Each tab keeps its place. (navigation/principles, multi-back-stacks)
- Predictive back supported; no touch target or drag under the system gesture areas. (patterns/predictive-back)
- Content draws edge to edge behind transparent system bars. (foundations/system-bars)
- Touch targets at least 48 dp; text in sp, body at least 12 sp; contrast 4.5:1 for text, 3:1 for the rest; no action reachable by gesture alone; colour never the only signal. (foundations/accessibility)
- The pump connection runs as a connectedDevice foreground service with a notification that cannot be dismissed. (fgs/service-types) It makes no sound. (ours)
- A bolus being delivered is a Live Update: it has a start and an end, the user began it, and it is worth watching. (ours, from live-update's criteria)
- Dark theme only for now; a light theme has not been designed. Glucose colours stay fixed and are never shifted toward the wallpaper. (ours)

## Not confirmed
- m3.material.io could not be read. Still to check there: when to use a bottom sheet, a dialog or a full screen, and navigation label rules.

## Amendments
- 2026-12-16 Connor, on the five tabs, what each owns, and Settings behind an icon: "Yeah, that all seems reasonable. Please just make sure you're familiarizing yourself with Android's design philosophies as you recommend these things."
- 2026-12-16 Connor, on Bolus and Log carbs as two separate actions: "Yeah.That's fine. I think while you're on that screen it just needs to be clear, like that you're logging carbs or calculating carbs for a bolus. [...] But again avoid microcopy".
- 2026-12-16 Connor, on where Bolus and Log carbs sit on Now: "Side by side", above the tab bar. Picture: `mockups/now/p1-actions.png`, left.
- 2026-12-16 Connor, on the look: "keep the websites look [...] we match the design language of each platform we build for. But we maintain design cohesion through colors, icons, etc." The phone is flat, in Android's language, with Harmonic's colours, icons and words. The watch's lit buttons, glow and coloured top stay on the watch. Picture: `mockups/now/p2-look.png`, left.
- 2026-12-16 Connor, on pump details on Now: "we'd only [...] go to the pump screen for" them. Now shows no insulin left, battery or Control-IQ. When there is an alert, a low battery or a low cartridge, the Pump tab carries an exclamation badge. Picture: `mockups/now/p3-pump.png`, right, plus the badge.
- 2026-12-16 Connor, first Bolus screen rejected: "the visual hierarchy of that page is junk". Picture: `mockups/now/p4-bolus.png`.
- 2026-12-16 Connor, on Bolus: "carbs and dose can carry the same weight". Two screens. First: enter carbs and blood sugar (filled in, and he can change it, which changes the correction) and see the calculated bolus. Next: "a bolus recap with like the calculation", then Deliver.
- 2026-12-16 Connor, on the full-screen Bolus: "I don't necessarily love that you've made this all full screen and all the controls are like pinned to the bottom". Picture: `mockups/now/p6-bolus.png`. The two-step flow was not objected to.
- 2026-12-16 Connor, on Bolus as a panel that slides up over Now: "Do it." Step one: carbs, blood sugar (filled in, editable), the dose labelled Bolus, Next. Step two: the recap, carbs plus correction minus on board, the dose with − and +, Deliver. A tap outside does not close it; swiping down or Back does. Picture: `mockups/now/p7-panel.png`, with the label from `p8-carbs.png`.
- 2026-12-16 Connor, Log carbs as a panel: "I like it". Teal, type the carbs, tap Log, logged at the current time. Picture: `mockups/now/p8-carbs.png`, right.
- 2026-12-16 Connor, after Deliver on the phone: "I like it". The panel shrinks to the units and "Sent to pump" and closes by itself; on Now, Bolus becomes a red Cancel bolus and the last-bolus cell reads "Bolus sent" while it runs. No progress count: the pump reports only requesting, delivering or finished. Picture: `mockups/now/p9-sent.png`.
- 2026-12-16 Connor, on dashes with "No reading" on the phone: "we're back to the dash dash no reading not being coherent design language". No dashes on the phone; amber "No reading" takes the number's place, as on the watch's Actions and glance.
- 2026-12-16 Connor, no reading on the phone, replacing the line above: "Amber dashes on both". Two amber dashes where the number goes, amber "No reading" under them. Picture: `mockups/now/p12-amber.png`, left.
- 2026-12-16, pump not connected on Now, shown and not commented on: "Pump not connected" replaces the insulin row, Bolus is dark and cannot be tapped, Log carbs still works, the Pump tab has its badge. Picture: `mockups/now/p10-states.png`, right.
- 2026-12-16 Connor, on keeping Day, Queue and Overview as the website locked them: "I'd be cool with a redesign. Like a light pass". Same content, Now's look. The website's Day for comparison: `mockups/now/web-day.png`.
- 2026-12-16 Connor, light pass on Day: "I like it". Chart first, then Lows and Rises, Insulin as a card, then the day's list. No key above the chart, no percentages beside the insulin amounts, no basal scale numbers. Sensor gaps, the pattern mark, sleep, suspends and the count on the tab stay. Picture: `mockups/now/d1-day.png`, right.
- 2026-12-16 Connor, on the Day chart: "have a way to full screen the chart and it includes the key"; upright, not sideways; "you also get the event log along with it", without the insulin stats and the Lows row; "the event log scrolls independently of the chart". Picture: `mockups/now/d2-full.png`.
- 2026-12-16 Connor, the Day chart opened up: "I like it". A button in the chart's corner opens it; chart and key stay put, the log scrolls under them; X or Back closes it. Picture: `mockups/now/d2-full.png`, right.
- 2026-12-16 Connor, light pass on Queue with Changes folded in: "I like it". The watched change is a card at the top (setting, old to new, day n of 14), gone when nothing is watched; suggestions follow in rank order, the first open; previous changes and snoozed at the bottom of the list. Glossary words kept. Picture: `mockups/now/u1-queue.png`, right.
- 2026-12-16 Connor, an open setting suggestion and the watched change: "I like them". The change shows In range, Below 70, Above 180 and Mean; GMI and the reading count are left out. Done still means he made the change on the pump; it changes nothing itself. Picture: `mockups/now/u2-open.png`.
- 2026-12-16 Connor, on the name Queue: "let's go with insights in the light bulb". The tab and its title are Insights, with a light bulb icon. Pictures drawn earlier may still say Queue. Picture: `mockups/now/n1-name.png`, left.
- 2026-12-16 Connor, light pass on Overview: "I like it". In range leads with its bar and ranges in one card; Mean, GMI and CV; no separate Below 70 and Above 180; no key or meal bars on the glucose profile. Basal estimate, Meal size, Insulin summary and Bolus review follow in the same cards. Picture: `mockups/now/o1-overview.png`, right.
- 2026-12-16, correction to the approved structure: Pump was listed with stop and resume insulin, temp rate, profile changes, cartridge and limits. ControlX2 turns those off for the t:slim X2 (`Actions.kt:218`, `ProfileActions.kt:217`, `CGMActions.kt:185`, `CartridgeActionsMenuScreen.kt:54`, `Notifications.kt:174`). To be told to Connor with the first Pump picture.
- 2026-12-16 Connor, reopening Overview: the three numbers are "not centered", and "I don't like that you dropped percentages from the in-range view". % signs go back on the ranges and the numbers are centered. Below 70 and Above 180 under discussion. Picture: `mockups/now/o2-overview.png`.
- 2026-12-16 Connor, Below 70 and Above 180 on Overview: "bring them back but put them on the bottom not on the top". Mean, GMI and CV first, then Below 70 and Above 180, all centered with their arrows. This replaces the earlier approval where they differ. Picture: `mockups/now/o3-overview.png`.
- 2026-12-16 Connor, Below 70 and Above 180 inside the In range block: "Ooh, that's good." In range with its bar, then Below 70 and Above 180 side by side with their arrows, each over the two ranges that add up to it; Mean, GMI and CV centered in their own card. This replaces the two lines above. Picture: `mockups/now/o4-overview.png`, right.
- 2026-12-16 Connor, the Pump page, after being told it cannot stop insulin, set temp rates or change profiles on his t:slim X2: "I like it". Read only: insulin left, battery, Control-IQ, site and cartridge, sensor, active profile, connection. An alert sits at the top and is cleared on the pump. Picture: `mockups/now/m1-pump.png`.
- 2026-12-16 Connor, Settings: "I like it". Opens from the gear over any tab, with Back. Dexcom, Watch and Tandem Source with their state, amber when one stops; Glossary; Send a problem report. No Nightscout, xDrip or debug settings, no token; the pump profile is on Pump. Picture: `mockups/now/s1-settings.png`.
- 2026-12-16 Connor, bolus trouble on the phone: "Yes, carry them over". Every bolus and carbs state locked in `garmin-pump/docs/design/watch-app.md` applies on the phone in the same panel, with the same words, buttons and closing behaviour: sending, not sent, no answer, checking, canceling, canceled, cancel with no answer, logging, logged, not logged. Picture of two: `mockups/now/p13-trouble.png`.
- 2026-12-16 Connor, the Lows panel on Day: "I like it". Tapping Lows or Rises slides up the Bolus-style panel, one question at a time ("1 of 2"): time and reading, small chart, Carbs with Yes, No, False low, and Not sure beneath. Yes opens the grams box and Next in place of Not sure. Rises have no False low. No swipe for Not sure; swipe down closes the panel. Picture: `mockups/now/d3-lows.png`.
- 2026-12-16 Connor, Overview's lower cards (Basal estimate, Climb by meal size, Insulin summary, Bolus review): "Yeah, these are fine. They're not my favorite, but it was fine. I like the data they give, I think. I can always come back to these." Accepted for now, NOT a liked look: keep the data, the presentation is open to revisit. Picture: `mockups/now/o5-lower.png`.
- 2026-12-16 Connor, the date picker on Day. He rejected the website's month grid: lows and rises counts and percentages "very busy", "ugly as a calendar. And hard to read like what is the date versus the percentage". Kept: "the continuous line of my blood glucose as a forever continuous line is sick." Percentage: "doesn't have to stay". Chosen, with my recommendation: "I think the week's view is good." Weeks stacked, one line running on from week to week, dates the only numbers, scroll up for older weeks, no month arrows, tap a day to open it. Picture: `mockups/now/d7-views.png`, A.
- 2026-12-16 Connor, Now when low and with an old reading: "I like them". Low: number, arrow, end of the line and its dot red. Old reading, up to 30 minutes: grey number and arrow, amber age, solid dot at the last reading, dotted trail to a hollow ring at now. Picture: `mockups/now/p14-low-old.png`.
- 2026-12-16 Connor, Pair pump: "Yep, that's good." Steps on the pump, six code boxes, connects after the last digit; "Code didn't work" clears the boxes; a 16-character code swaps to one long field. He asked for instructions to unpair and stop the Tandem app first (next entry). Picture: `mockups/now/m2-pair.png`.
- 2026-12-16 Connor, Before you pair: "Yes, that covers it". A page ahead of Pair pump: Stop the t:slim app (Open goes to its Android app settings, he taps Force stop), Unpair the pump (Open goes to Bluetooth settings), Unpair Device on the pump, Next directly under the steps. Picture: `mockups/now/m3-before.png`, left.
- 2026-12-16 Connor, the Dexcom page: "yep that's fine". Opened from Settings → Dexcom. Signed out: Username and Password, then Sign in. Signed in: a card with Account and Last reading ("3 min ago"), then Sign out. Password refused: amber "Wrong password" above the boxes, the username kept, the password emptied and its box highlighted. Settings' Dexcom row reads the last reading's age, or "Not signed in". Picture: `mockups/now/dx1-dexcom.png`.
- 2026-12-16 Connor, the Dexcom page's other two refusals: "Yeah, whatever." A locked account reads "Account locked"; any other refused sign-in reads "Sign-in refused". Both amber, in the place of "Wrong password", on the page and on Settings' Dexcom row.
- 2026-12-17 Connor, after first using the app: "clicking pump not connected should send me to the pump screen to connect the pump". Tapping "Pump not connected" on Now opens the Pump tab. The row looks as before. This adds to the 2026-12-16 not-connected entry.
- 2026-12-17 Connor, on the Bolus recap: "yes, make the recap add up". Carbs plus correction minus On board is the dose, exactly as shown. On board is only the insulin on board the calculator took off: all of it when the correction went in, as much as the correction when what is on board covers it, never the pump's whole insulin on board. Every line is rounded down as the dose is. All of it is ControlX2's calculator's answer, never worked out again in Harmonic. This replaces the recap's "lines need not add up" of the 2026-12-16 Bolus panel entry; Now's On board cell still prints what the pump reports. Pictures: `mockups/now/p7-panel.png`, right, and the picture test `bolus_recapOnBoardCovers`.
- 2026-12-17 Connor, on insulin amounts: "insulin amounts are two decimal places, not 1". Every insulin amount the phone shows, steps and delivers is in hundredths of a unit: the Bolus panel's dose, − and + (0.01 U a tap), the recap's lines, On board, the last bolus, the bolus in progress and what a canceled bolus delivered. The t:slim X2 delivers in 0.01 U steps from 0.05 U, as ControlX2's own Bolus window does, so a dose under 0.05 U offers no Next and − stops at 0.05 U. The Pump tab's basal already shows hundredths; Insulin left is the pump's whole units. The watch's messages carry hundredths under version 2. Pictures: every Now and Bolus picture above, redrawn.
- 2026-12-17 Connor, on insulin amounts, carried to Day: "insulin amounts are two decimal places, not 1". Day prints every insulin amount in hundredths too: the Insulin card's total and its Basal, Meal, Correction and Control-IQ parts (62.40 U, 29.40), and the day's list. Counts, carbs and glucose stay as drawn. Pictures: `mockups/now/d1-day.png`, right, and `d2-full.png`, redrawn.
- 2026-12-17, Connor's "insulin amounts are two decimal places, not 1" applied to Overview, settled by the coordinator: every insulin amount on Overview's lower cards prints in hundredths of a unit: Average daily insulin, Basal and Bolus on Insulin summary, and every line of Bolus review. Average daily boluses and their Manual and Control-IQ lines are counts and keep one decimal; Average daily carbs stays whole grams. Picture: `mockups/now/o5-lower.png`, redrawn.
- 2026-12-17 Connor, on insulin amounts, applied to Insights: "insulin amounts are two decimal places, not 1". Every insulin amount Insights shows is in hundredths of a unit: a basal suggestion's programmed and suggested rates, its Estimate and Range, and the watched change's old and new rates (for example 1.80 → 1.44 U/h). The programmed and suggested rates are served at the pump's own precision and are printed exactly; the Estimate and Range are the engine's estimate, printed to hundredths. A carb ratio is grams per unit, not an insulin amount, and keeps the one decimal the pump stores. `u1-queue.png` and `u2-open.png` already show hundredths, so neither is redrawn.
- 2026-12-17 Connor, on Insights' previous changes, snoozed and snoozing, drawn for him as a proposal: "keep it rolling", relayed by the coordinator; he will judge it on his phone. The list ends with a card of two rows, Previous and Snoozed, each with its count and each shown only when it has something. Previous lists every earlier Trial, newest first: setting and block, old → new and the date, and the engine's result (Better, Unclear, Worse) on the right. Snoozed lists each snoozed suggestion with "Until" its date and Restore. Swiping a suggestion's row or open card left over an amber Snooze snoozes it, and a bar above the tab bar reads "Snoozed until" its date with Undo; a screen reader offers Snooze as an action on the row. Picture: `mockups/now/u3-more.png`.
- 2026-12-17 Connor, the Tandem Source page: "yes, merge the Tandem Source page". Locked as drawn: signed out, signed in with the Uploads switch and Last upload, an upload that failed, and a refused password, with the words and Settings row in the Tandem Source page section below. The Uploads switch row is approved with it. Picture: `mockups/now/ts1-tandem-source.png`.

## The Tandem Source page (issue #19), locked 2026-12-17
Built the way the Dexcom page (dx1) is: the same top bar, sign-in boxes, card rows, buttons and amber words. Pictures: `mockups/now/ts1-tandem-source.png`, drawn from the built screens' picture tests.
- Opened from Settings → Tandem Source. Signed out: Email and Password, then Sign in.
- Signed in: a card with Account (the email), Uploads (a switch) and Last upload ("2:05 PM", "Dec 16, 2:05 PM" on another day, or "None yet"), then Sign out.
- The Uploads switch is the one part the Dexcom page does not have: a card row with a switch, flipped by tapping anywhere on the row. Signing in turns uploads on and uploads once at once; turning them on uploads once at once; signing out turns them off.
- When the newest upload failed, its words sit in amber over the card, where "Wrong password" sits on the Dexcom page, and Last upload keeps the last one that went through. The words: "Can't reach Tandem Source", "Tandem Source sign-in failed", "Tandem Source refused the upload", "Couldn't read the pump", "Upload failed".
- A refused sign-in, on the page or during an hourly upload, reads "Wrong password" over the boxes, keeps the email, and empties and highlights the password; nothing is uploaded until he signs in again. Any other answer to a sign-in reads "Sign-in refused"; no answer reads "Can't reach Tandem Source".
- Settings' Tandem Source row, as s1 locked it: grey "Synced 2:05 PM" (only the day for an older one), amber "Not synced" while the newest upload failed. Also "Off", "No upload yet" and "Not signed in" in grey, and a refusal's words in amber.

## Review findings, 2026-12-16 (cold critique, one pass; 12 findings)
Fixed in the pictures: the old-reading dot now sits at its number; Pump's 7:30 AM carb ratio matches the Bolus recap; the Open buttons are 48 dp.
Open, to take to Connor one at a time:
1. DONE. Now after "No answer from pump" is closed: "Looks good". Check again takes Bolus's place until the pump answers; the last-bolus cell reads "No answer" in amber over the units asked for. Picture: `mockups/now/p15-unsure.png`, right.
2. DONE. Bolus panel's blood sugar when the reading is old or missing: "yeah, that's good". Old (up to 30 minutes): filled in, with its age in amber beside it. No reading: amber "No reading" in the box, dose from carbs alone, and he can type a value. Picture: `mockups/now/p16-bg.png`.
3. Lows count on Day against the panel's "1 of 2", and questions about other days.
4. Peak and Nadir on Insights: a level in one place, a rise or fall in another.
5. Carb ratio and correction factor written "1:34" on Pump, "1 U per 34" in the recap.
6. Basal estimate's triangles have no key entry.
7. Meal on Day, Food on Overview; where Override goes on Day.
8. Pairing: connecting, could not connect, the 16-character field; Pump when not connected.
9. The notifications: pump connection, and a bolus being delivered.
10. Today on Day, ending at the current time.
11. Whether On board counts a bolus while it is being delivered.

2026-12-16 Connor, delegating the rest: "I think I've made enough decisions. I I think I trust you at this point to get these all rendered. let's let's get building". And on organizing the work, "with raising to me for testing as needed for as a human": "I'm leaving that up to you." Findings 3 to 11 are the coordinator's to settle under this page's rules; looks he approved stay as they are.

## Details settled by the coordinator, 2026-12-16, under Connor's delegation
- Lows and Rises count every unanswered question, not only the open day's, as on the website. The row's number always equals the panel's total, and each question prints its own date and time.
- Peak and Nadir are always a glucose level, as the glossary defines them. The difference from Typical sits beside the level as ▲ or ▼ with its amount, and is never labelled Peak or Nadir by itself. This corrects the closed rows on Insights.
- Pump's profile table puts units in its column headings (U/h, g/U, mg/dL/U) and plain numbers under them, so a correction factor cannot be read as a carb ratio. The Bolus recap keeps "1 U per 10 g" and "1 U per 34".
- Basal estimate's key gains one entry for its triangles: "Suggested", ▲ to raise and ▼ to lower.
- Meal (Day) and Food (Bolus review) both stay: the glossary defines them as different amounts. An overridden bolus for carbs is a Meal on Day.
- Pairing: after the last digit, "Connecting" in the same place as the boxes, no button. Success returns to Pump. "Couldn't connect" in amber, with Try again. The 16-character code is one wide field with the letter keyboard, split in fours as it is typed.
- Pump when not connected: an amber "Not connected" row on top that opens Before you pair; the last known values stay, grey, under "As of 2:10 PM".
- Connection notification (silent, cannot be dismissed): the reading, its arrow and age, then On board. The words match Now for old, missing and not connected.
- Bolus notification while one is delivering: "Bolus 6.70 U", "Sent to pump", and Cancel bolus. It follows the panel's words for canceling, canceled, no answer (Check again) and a cancel with no answer (Try again).
- Today on Day ends at the current time: the line stops there and the rest of the chart is empty.
- On board on Now always prints what the pump reports. Nothing is added to it while a bolus runs; the cell beside it says the bolus was sent. (The Bolus recap's On board is what the calculator took off: 2026-12-17.)
- Overview's states the pictures do not draw are carried over from the website, 2026-12-17: before the engine's first answer, the window switch over three empty cards, with no spinner and no words; a figure the engine does not serve prints "–" alone, and a figure with nothing in the period before prints without ▲ or ▼; a card with nothing in it keeps its title and reads "No data" in the label colour where its chart or table goes. Each window keeps its last answer, so a switch never shows the empty cards again. Picture tests: `overview_waiting`, `overview_noPrevious`, `overview_noData`.
