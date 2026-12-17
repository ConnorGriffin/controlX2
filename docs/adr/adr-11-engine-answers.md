# ADR 11 — Day and Overview answered by the engine on the phone

Status: accepted, 2026-12-17. Builds on `adr-11-phone-data.md` (the store on the phone) and `docs/phone-engine.md` (the engine runs on Android unchanged).

## Decision

Day and Overview show the answers of Harmonic's engine, computed on the phone from the phone's own store (`:harmonic-data`).

1. **The engine's own functions, called directly.** Each answer is built by the function the harmonic server's route calls, with the route's arguments: `summarize_outcomes`, `build_time_of_day_windows`, `build_meal_size_windows`, `build_insulin_windows` and `analyze` for Overview; `timeline`, `list_carb_entries`, `build_model_view`, `build_day_navigator`, `build_pending_prompts` and `cgm_day_bounds` for Day (`harmonic_data/answers.py`). FastAPI is not on the phone; the routes add only caching, so nothing of what an answer says is written twice. Answering a prompt does what `POST /api/prompts/answer` does, with the store's own two writes.
2. **The server's derived-results file keeps the answers.** Every answer goes through the engine's `derived_artifacts.load_or_compute`, keyed by the store's recorded-data revision, into `harmonic.sqlite.derived.sqlite` beside the store. Overview's five parts use the server's own keys and markers. Answers the phone shapes itself use `phone-` markers: a day (its timeline, carbs and findings together), a month's picker, the prompts, and each window's basal slots trimmed to the five fields the Overview reads (the slots' evidence is 95% of the analysis and is not kept).
3. **Last answers stay on screen.** Each screen opens on what is saved: the answer for the store as it is, else the newest from before the last write (`load_latest_prior`, as the server serves a predecessor). It then computes in the background, one computation at a time and apart from the store's writer, and each answer replaces the old one only when it lands.
4. **Computed again after each write, while Harmonic is on screen.** `HarmonicData` counts its writes: pump history, Dexcom readings, carbs, a prompt's answer, the move. After a write, Overview's three windows, Day's frame and prompts, the day Day last opened and the months the picker last reached are computed again, but only while the app is on screen. A write made in the background is computed when the app comes back. Other days are computed again when Day next opens them.
5. **Now's Log carbs writes Harmonic's carb log** (`HarmonicData.logCarbs`), at the time it is logged, as an exact amount. It no longer goes through the bolus layer, which nothing read it from.

## Why

- The charter's reuse rule: the engine already decides every number, and its derived-results file already decides when a saved answer still holds. A Kotlin cache or a second copy of a route would drift from the server.
- The store's revision advances on every write, and the sync writes every five minutes while readings arrive. Computing in the background after each one would run the engine all day; `docs/phone-engine.md` measured up to 25 s for the whole roster at a year of history on the emulator, and a large background process is the first Android stops.

## Costs and limits

- **Saved answers from another engine version are deleted** at the first computation after an update. On the phone the engine reads its source from the app's package, where its own fingerprint finds no files (measured on the emulator: zero files, the empty hash), so its mark would not change between versions. The app keeps the engine's commit in its preferences and deletes the file when it changes.
- **The Meal size card's whiskers and its time to peak are blank.** The engine serves each meal size's median and quartiles only (`meal-size-v4`, at the pin and on harmonic `main`); the card's 10th and 90th percentiles and time to peak are read as not served, so it prints "–" and draws no whisker.
- **A prompt answered more than its grace ago** (3 hours) can show as answered until the next write, because saved prompts are keyed by the store's revision, not the clock.
- **The follow-up reconcile** the server runs after a carbs or prompt write (`reconcile_ingested_follow_up`) is not run: it moves Trial and Focus state, which only Insights reads. Insights' wiring decides it.
- **The watch's Log carbs** still goes through the bolus layer, so its carbs are not in Harmonic's carb log yet.
