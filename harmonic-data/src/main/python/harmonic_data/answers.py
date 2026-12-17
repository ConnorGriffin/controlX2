"""The engine's answers for Harmonic's Day and Overview, computed on the phone.

Each answer is what the harmonic server's route returns for it, built by the same
engine function the route calls: ``GET /api/outcomes``, ``/api/explore/...``,
``/api/analyze``'s ``basal``, ``/api/timeline``, ``/api/carbs``, ``/api/model-view``'s
``findings``, ``/api/day-navigator``, ``/api/prompts`` and ``/api/status``'s data days.

Answers are kept in the engine's own derived-results file beside the store
(``derived_artifacts``, the server's ``<db>.derived.sqlite``), keyed by the store's
recorded-data revision as the server keys them. So a restart opens on the last
answers, and an answer is computed again only after a write to the store.

``saved=True`` computes nothing: it returns the answer saved for the store as it is
now, else the newest saved before the last write, else ``None``. The app shows that
at once, then asks again without it.
"""

from __future__ import annotations

import json
import os
import shutil
import sys
from datetime import date, datetime, timedelta

from ciq_autotune.analyze import analyze
from ciq_autotune.analyzers.scenario import build_model_view
from ciq_autotune.day_navigator import build_day_navigator
from ciq_autotune.derived_artifacts import load_latest_prior, load_or_compute
from ciq_autotune.events import CarbEntry, format_t, parse_t
from ciq_autotune.explore_time_of_day import _TARGET_RANGE, build_time_of_day_windows
from ciq_autotune.insulin_summary import build_insulin_windows
from ciq_autotune.meal_size import build_meal_size_windows
from ciq_autotune.outcomes import summarize_outcomes
from ciq_autotune.pending_prompts import SOURCE_BY_DETECTOR, build_pending_prompts
from ciq_autotune.store import Store
from ciq_autotune.timeline import timeline

# The Overview's windows, as the server's TIME_OF_DAY_DAYS.
WINDOWS = (14, 30, 90)


class _NotSaved(Exception):
    """Raised in place of computing, to read only what is saved."""


def _fixed(store_path: str, key: tuple, marker: str, compute, saved: bool):
    """One answer from the derived-results file, computed and saved when missing.

    The server's own keys and markers are used where the answer is the server's
    whole payload; an answer the phone shapes itself has a ``phone-`` marker."""
    if not saved:
        return load_or_compute(store_path, key, compute, shape_marker=marker)

    def not_saved(store):
        raise _NotSaved

    try:
        return load_or_compute(store_path, key, not_saved, shape_marker=marker)
    except _NotSaved:
        prior = load_latest_prior(store_path, key, shape_marker=marker)
        return prior.value if prior is not None else None


# The fields of each basal slot the Overview reads; the slot's evidence (its
# nights, their readings) is the most of the analysis and is left out.
_BASAL_FIELDS = ("slot", "current", "estimate", "asserts_move", "direction")


def _basal(window: int):
    """``/api/analyze?window=``'s ``basal``, as the server computes it for the Overview."""
    def compute(store):
        result = analyze(store, window_days=window, carb_entries=store.carb_entries(),
                         prompt_responses=store.prompt_responses())
        return [{k: slot[k] for k in _BASAL_FIELDS} for slot in result.to_dict()["basal"]]
    return compute


def overview(store_path: str, saved: bool = False) -> str:
    """Every Overview window's answer, as JSON keyed "14", "30" and "90".

    A window is ``null`` when one of its parts has no answer (only with ``saved``)."""
    time_of_day = _fixed(store_path, ("explore-time-of-day",), "time-of-day-v2",
                         build_time_of_day_windows, saved)
    meal_size = _fixed(store_path, ("meal-size",), "meal-size-v4", build_meal_size_windows, saved)
    insulin = _fixed(store_path, ("insulin",), "insulin-v1", build_insulin_windows, saved)
    out = {}
    for w in WINDOWS:
        outcomes = _fixed(store_path, ("outcomes", w), "outcomes-v1",
                          lambda store, w=w: summarize_outcomes(store, window_days=w).to_dict(), saved)
        basal = _fixed(store_path, ("analyze-basal", w), "phone-analyze-basal-v1", _basal(w), saved)
        parts = (time_of_day, meal_size, insulin, outcomes, basal)
        out[str(w)] = None if any(p is None for p in parts) else {
            "outcomes": outcomes,
            "time_of_day": time_of_day[str(w)],
            "basal": basal,
            "meal_size": meal_size[str(w)],
            "insulin": insulin[str(w)],
        }
    return json.dumps(out)


def status(store_path: str, saved: bool = False) -> str:
    """Day's frame: the first and latest days with readings, the target range, and
    the prompts (``null`` with ``saved`` when none are saved)."""
    with Store.open(store_path) as store:
        earliest, latest = store.cgm_day_bounds()
    prompts = _fixed(store_path, ("prompts",), "phone-prompts-v1",
                     lambda store: [p.to_dict() for p in build_pending_prompts(store)], saved)
    return json.dumps({"earliest_data_day": earliest, "latest_data_day": latest,
                       "target_range": _TARGET_RANGE, "prompts": prompts})


def _day(iso: str):
    def compute(store):
        d = date.fromisoformat(iso)
        start = datetime(d.year, d.month, d.day)
        end = start + timedelta(days=1)
        return {
            "timeline": timeline(store, start, end),
            "carb_entries": store.list_carb_entries(format_t(start), format_t(end)),
            "findings": build_model_view(store, d)["findings"],
        }
    return compute


def day(store_path: str, iso: str, saved: bool = False) -> str:
    """One day (``YYYY-MM-DD``) from midnight to midnight: its timeline, carb log
    entries and findings."""
    return json.dumps(_fixed(store_path, ("day", iso), "phone-day-v1", _day(iso), saved))


def navigator(store_path: str, month: str, saved: bool = False) -> str:
    """The date picker's days for ``month`` (``YYYY-MM``)."""
    return json.dumps(_fixed(store_path, ("day-navigator", month), "phone-day-navigator-v1",
                             lambda store: build_day_navigator(store, month), saved))


def answer_prompt(store_path: str, detector: str, anchor_t: str, answer: str,
                  grams=None) -> str:
    """Records his answer to a prompt, as ``POST /api/prompts/answer`` does: any
    earlier answer is cleared first, and a carbs answer logs its carbs at the
    prompt's time in the same write. Carbs remembered later are an estimate."""
    anchor = parse_t(anchor_t)
    with Store.open(store_path) as store:
        store.clear_prompt_response(detector=detector, anchor_t=anchor)
        if answer == "carbs":
            entry = CarbEntry(t=anchor, grams=float(grams),
                              certainty="estimate", source=SOURCE_BY_DETECTOR[detector])
            carb_id, resp_id = store.record_carb_entry_with_response(
                entry, detector=detector, anchor_t=anchor, answer="carbs")
            return json.dumps({"answer": "carbs", "carb_entry_id": carb_id,
                               "prompt_response_id": resp_id})
        resp_id = store.record_prompt_response(detector=detector, anchor_t=anchor, answer=answer)
        return json.dumps({"answer": answer, "prompt_response_id": resp_id})


def main(argv=None) -> int:
    """Writes every answer for a database's latest day to a folder, for the app's tests:
    ``python -m harmonic_data.answers <database> <folder>``. It computes on a copy
    in the folder and leaves the database as it was."""
    source, folder = (argv if argv is not None else sys.argv[1:])
    os.makedirs(folder, exist_ok=True)
    store_path = os.path.join(folder, "store.sqlite")
    for leftover in (store_path, store_path + "-wal", store_path + "-shm", store_path + ".derived.sqlite"):
        if os.path.exists(leftover):
            os.remove(leftover)
    shutil.copyfile(source, store_path)
    frame = json.loads(status(store_path))
    latest = frame["latest_data_day"]
    files = {
        "overview.json": overview(store_path),
        "status.json": json.dumps(frame),
        "day.json": day(store_path, latest),
        "navigator.json": navigator(store_path, latest[:7]),
    }
    for name, text in files.items():
        with open(os.path.join(folder, name), "w") as f:
            f.write(text)
    return 0


if __name__ == "__main__":
    sys.exit(main())
