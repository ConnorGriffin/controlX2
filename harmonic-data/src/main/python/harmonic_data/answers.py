"""The engine's answers for Harmonic's Day and Overview, computed on the phone.

Each answer is what the harmonic server's route returns for it, built by the same
engine function the route calls: ``GET /api/outcomes``, ``/api/explore/...``,
``/api/analyze``'s ``basal``, ``/api/timeline``, ``/api/carbs``, ``/api/model-view``'s
``findings``, ``/api/day-navigator``, ``/api/prompts`` and ``/api/status``'s data days.

Answers are kept in the engine's own derived-results file beside the store
(``derived_artifacts``, the server's ``<db>.derived.sqlite``), keyed by the store's
recorded-data revision as the server keys them. So a restart opens on the last
answers, and an answer is computed again only after a write to the store.

A day and a month of the date picker are kept apart from those, keyed by a digest of
the rows they read (``_Pass.kept``), so a write elsewhere leaves them current: a new
reading recomputes today and the engine's last 30 days, not a day from March.

Every function returns ``{"answer": ..., "current": ...}``. ``saved=True`` computes
nothing: it returns the answer saved for the store as it is now (current), else the
newest saved before the last write (not current), else ``None``. The app shows that
at once, then asks again without it, which computes and is always current.

Each call shares one read of the whole glucose and basal history among its pieces
(``shared_reads``): on the phone that read is most of what they cost.
"""

from __future__ import annotations

import hashlib
import json
import os
import shutil
import sqlite3
import sys
from datetime import date, datetime, timedelta

from ciq_autotune.analyze import analyze
from ciq_autotune.analyzers.scenario import build_model_view
from ciq_autotune.day_navigator import build_day_navigator
from ciq_autotune.derived_artifacts import load_latest_prior, load_or_compute
from ciq_autotune.events import format_t
from ciq_autotune.explore_time_of_day import _TARGET_RANGE, build_time_of_day_windows
from ciq_autotune.insulin_summary import build_insulin_windows
from ciq_autotune.meal_size import build_meal_size_windows
from ciq_autotune.outcomes import summarize_outcomes
from ciq_autotune.pending_prompts import build_pending_prompts
from ciq_autotune.store import Store
from ciq_autotune.timeline import timeline

from harmonic_data.shared_reads import one_read

# The Overview's windows, as the server's TIME_OF_DAY_DAYS.
WINDOWS = (14, 30, 90)


class _NotSaved(Exception):
    """Raised in place of computing, to read only what is saved."""


class _Pass:
    """One call's answers: whether every one of them is for the store as it is now."""

    def __init__(self, store_path: str, saved: bool):
        self.store_path, self.saved, self.current = store_path, saved, True

    def fixed(self, key: tuple, marker: str, compute):
        """One answer from the derived-results file, computed and saved when missing.

        The server's own keys and markers are used where the answer is the server's
        whole payload; an answer the phone shapes itself has a ``phone-`` marker."""
        if not self.saved:
            return load_or_compute(self.store_path, key, compute, shape_marker=marker)

        def not_saved(store):
            raise _NotSaved

        try:
            return load_or_compute(self.store_path, key, not_saved, shape_marker=marker)
        except _NotSaved:
            self.current = False
            prior = load_latest_prior(self.store_path, key, shape_marker=marker)
            return prior.value if prior is not None else None

    def kept(self, key: str, marker: str, inputs, compute):
        """One answer kept in the phone's own file beside the store, keyed by ``inputs``:
        a digest of every row the computation reads. While the digest is unchanged the
        kept answer is current and nothing is computed. The digest is taken before the
        computation, so a write landing during it leaves the answer older, never newer."""
        with Store.open(self.store_path) as store:
            digest = hashlib.sha256((marker + "\n" + inputs(store.conn)).encode()).hexdigest()
        with _kept_file(self.store_path) as kept:
            row = kept.execute("SELECT digest, payload FROM kept WHERE key=?", (key,)).fetchone()
        if row is not None and row[0] == digest:
            return json.loads(row[1])
        if self.saved:
            self.current = False
            return json.loads(row[1]) if row is not None else None
        value = json.loads(json.dumps(self.fixed((key,), marker, compute)))
        with _kept_file(self.store_path) as kept:
            kept.execute("INSERT OR REPLACE INTO kept(key, digest, payload) VALUES(?,?,?)",
                         (key, digest, json.dumps(value)))
        return value

    def answer(self, value) -> str:
        return json.dumps({"answer": value, "current": self.current})


def _answering(fn):
    """Runs ``fn(pass_, *args)`` with one shared history read, and returns its answer."""
    def call(store_path: str, *args, saved: bool = False):
        pass_ = _Pass(store_path, saved)
        with one_read():
            return pass_.answer(fn(pass_, *args))
    call.__name__, call.__doc__ = fn.__name__, fn.__doc__
    return call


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


@_answering
def overview(p: _Pass):
    """The Overview's light pieces for every window, keyed "14", "30" and "90":
    outcomes, glucose profile, Meal size and insulin. A window is ``null`` when one
    of them has no answer (only with ``saved``). Its basal estimate is ``basal``."""
    time_of_day = p.fixed(("explore-time-of-day",), "time-of-day-v2", build_time_of_day_windows)
    meal_size = p.fixed(("meal-size",), "meal-size-v4", build_meal_size_windows)
    insulin = p.fixed(("insulin",), "insulin-v1", build_insulin_windows)
    out = {}
    for w in WINDOWS:
        outcomes = p.fixed(("outcomes", w), "outcomes-v1",
                           lambda store, w=w: summarize_outcomes(store, window_days=w).to_dict())
        parts = (time_of_day, meal_size, insulin, outcomes)
        out[str(w)] = None if any(part is None for part in parts) else {
            "outcomes": outcomes,
            "time_of_day": time_of_day[str(w)],
            "meal_size": meal_size[str(w)],
            "insulin": insulin[str(w)],
        }
    return out


@_answering
def basal(p: _Pass, window: int):
    """One window's basal estimate: the analysis, the costliest piece of the Overview."""
    return p.fixed(("analyze-basal", window), "phone-analyze-basal-v1", _basal(window))


@_answering
def status(p: _Pass):
    """Day's frame: the first and latest days with readings, the target range, and
    the prompts (``null`` with ``saved`` when none are saved)."""
    with Store.open(p.store_path) as store:
        earliest, latest = store.cgm_day_bounds()
    prompts = p.fixed(("prompts",), "phone-prompts-v1",
                      lambda store: [x.to_dict() for x in build_pending_prompts(store)])
    return {"earliest_data_day": earliest, "latest_data_day": latest,
            "target_range": _TARGET_RANGE, "prompts": prompts}


KEPT_SUFFIX = ".kept.sqlite"


class _kept_file:
    """The phone's file of kept days and months, beside the store."""

    def __init__(self, store_path: str):
        self.conn = sqlite3.connect(store_path + KEPT_SUFFIX)
        self.conn.execute("CREATE TABLE IF NOT EXISTS kept (key TEXT PRIMARY KEY, digest TEXT NOT NULL, payload TEXT NOT NULL)")

    def __enter__(self):
        return self.conn

    def __exit__(self, *exc):
        with self.conn:
            pass
        self.conn.close()


def _rows(conn, sql: str, args=()) -> str:
    return repr([tuple(r) for r in conn.execute(sql, args)])


_LOW = 70  # the engine's low line: a low read grows past its window while the edge is at or under it


def _span(conn, lo: date, hi: date) -> str:
    """Every recorded row in ``[lo, hi)``; the store's revision too when a low runs across
    either edge, since the engine then reads past it."""
    a, b = f"{lo} 00:00:00", f"{hi} 00:00:00"
    parts = [_rows(conn, f"SELECT * FROM {table} WHERE t >= ? AND t < ? ORDER BY t, rowid", (a, b))
             for table in ("cgm_readings", "bolus_events", "basal_events", "pump_events", "carb_entries")]
    edges = conn.execute("SELECT bg FROM (SELECT bg, t FROM cgm_readings WHERE t >= ? AND t < ? ORDER BY t LIMIT 1) "
                         "UNION ALL SELECT bg FROM (SELECT bg, t FROM cgm_readings WHERE t >= ? AND t < ? ORDER BY t DESC LIMIT 1)",
                         (a, b, a, b)).fetchall()
    if any(bg is not None and bg <= _LOW for (bg,) in edges):
        parts.append(_revision(conn))
    # A flagged false low, the pump's settings and the prompts' answers are read whole.
    # Each capture of the settings is stamped after the last, so their count and the
    # newest stamp name them all.
    parts.append(_rows(conn, "SELECT * FROM prompt_responses ORDER BY id"))
    parts.append(_rows(conn, "SELECT count(*), max(captured_at) FROM profile_settings"))
    return "\n".join(parts)


def _revision(conn) -> str:
    return _rows(conn, "SELECT revision FROM recorded_data_revision")


def _day_inputs(iso: str):
    """What a day reads: its rows and two days either side (the findings' context), the
    last programmed basal before them, and, for a day in the engine's last 30 days, the
    whole store, whose newest reading ends the window its findings are attributed over."""
    def inputs(conn) -> str:
        d = date.fromisoformat(iso)
        lo, hi = d - timedelta(days=3), d + timedelta(days=4)
        parts = [_span(conn, lo, hi),
                 _rows(conn, "SELECT profile_basal_rate FROM basal_events WHERE t < ? AND profile_basal_rate IS NOT NULL "
                             "ORDER BY t DESC LIMIT 1", (f"{lo} 00:00:00",))]
        newest = conn.execute("SELECT max(t) FROM (SELECT max(t) AS t FROM cgm_readings UNION ALL SELECT max(t) FROM basal_events)").fetchone()[0]
        if newest is not None and d >= datetime.fromisoformat(newest).date() - timedelta(days=31):
            parts.append(_revision(conn))
        return "\n".join(parts)
    return inputs


def _month_inputs(month: str):
    """What a month of the date picker reads: its days and a week either side, and a day more."""
    def inputs(conn) -> str:
        first = date.fromisoformat(month + "-01")
        last = (first.replace(day=28) + timedelta(days=4)).replace(day=1)
        return _span(conn, first - timedelta(days=9), last + timedelta(days=9))
    return inputs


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


@_answering
def day(p: _Pass, iso: str):
    """One day (``YYYY-MM-DD``) from midnight to midnight: its timeline, carb log
    entries and findings."""
    return p.kept(f"day {iso}", "phone-day-v1", _day_inputs(iso), _day(iso))


@_answering
def navigator(p: _Pass, month: str):
    """The date picker's days for ``month`` (``YYYY-MM``)."""
    return p.kept(f"month {month}", "phone-day-navigator-v1", _month_inputs(month),
                  lambda store: build_day_navigator(store, month))


def main(argv=None) -> int:
    """Writes every answer for a database's latest day, and Insights, to a folder, for the app's tests:
    ``python -m harmonic_data.answers <database> <folder>``. It computes on a copy
    in the folder and leaves the database as it was."""
    source, folder = (argv if argv is not None else sys.argv[1:])
    os.makedirs(folder, exist_ok=True)
    store_path = os.path.join(folder, "store.sqlite")
    for leftover in [store_path + suffix for suffix in ("", "-wal", "-shm", ".derived.sqlite", ".derived.sqlite-wal", ".derived.sqlite-shm", KEPT_SUFFIX)]:
        if os.path.exists(leftover):
            os.remove(leftover)
    shutil.copyfile(source, store_path)
    frame = json.loads(status(store_path))["answer"]
    latest = frame["latest_data_day"]
    answers = {
        "overview.json": overview(store_path),
        "day.json": day(store_path, latest),
        "navigator.json": navigator(store_path, latest[:7]),
        **{f"basal-{w}.json": basal(store_path, w) for w in WINDOWS},
    }
    files = {name: json.dumps(json.loads(text)["answer"]) for name, text in answers.items()}
    files["status.json"] = json.dumps(frame)
    # Insights last: its read records the follow-up reconcile in the copy.
    from harmonic_data import server
    files["insights.json"] = server.read(store_path)
    for name, text in files.items():
        with open(os.path.join(folder, name), "w") as f:
            f.write(text)
    return 0


if __name__ == "__main__":
    sys.exit(main())
