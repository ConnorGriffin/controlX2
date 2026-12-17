"""Time Harmonic's engine on what the app's five tabs read (issue #10).

The same file runs on the phone (through Chaquopy) and on a computer (plain
CPython), against the same synthetic database and the same pinned engine. Each
piece is one engine call the harmonic server's warm roster makes
(``ciq_autotune/api.py``, ``warm_roster``), called directly: the server's cache,
its derived-results file and FastAPI are left out, because they decide when to
compute, not what.

For each piece it records the wall time, the peak memory and a SHA-256 of the
answer, written as canonical JSON. A computer's run writes the reference hashes;
the phone's run compares against them.

    python3.14 harmonic_bench.py --engine <dir holding ciq_autotune> \\
        --db <harmonic.sqlite> --reference reference.json
"""

from __future__ import annotations

import gc
import hashlib
import json
import os
import platform
import resource
import sys
import time
import tracemalloc
from datetime import datetime, timedelta

# The app tab each piece feeds (Insights is the web Queue and Changes), in the
# order the harmonic server's warm roster computes them.
PIECES = (
    ("overview", "time-of-day 14/30/90"),
    ("overview", "meal-size 14/30/90"),
    ("overview", "insulin 14/30/90"),
    ("overview", "outcomes 14"),
    ("overview", "outcomes 30"),
    ("overview", "outcomes 90"),
    ("insights", "analysis 30 pooled"),
    ("insights", "scenarios 30"),
    ("insights", "exposures 30"),
    ("insights", "findings"),
    ("insights", "guidance"),
    ("insights", "case files"),
    ("insights", "trials"),
    ("overview", "analysis 14"),
    ("overview", "analysis 30"),
    ("overview", "analysis 90"),
    ("day", "navigator"),
    ("day", "latest day"),
    ("day", "day before"),
)


def _without_clock(value):
    """The answer without ``generated_at``, the wall-clock time of the run, which
    is the one field that differs between two runs of the same engine on the same
    data."""
    if isinstance(value, dict):
        return {key: "-" if key == "generated_at" else _without_clock(item)
                for key, item in value.items()}
    if isinstance(value, (list, tuple)):
        return [_without_clock(item) for item in value]
    return value


def _digest(value) -> str:
    value = _without_clock(json.loads(json.dumps(value, default=str)))
    text = json.dumps(value, sort_keys=True, separators=(",", ":"), default=str,
                      ensure_ascii=False)
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def _peak_rss_kb() -> int:
    """The process's peak resident memory so far, in KiB."""
    try:
        with open("/proc/self/status") as status:
            for line in status:
                if line.startswith("VmHWM:"):
                    return int(line.split()[1])
    except OSError:
        pass
    peak = resource.getrusage(resource.RUSAGE_SELF).ru_maxrss
    return peak // 1024 if sys.platform == "darwin" else peak


def _reset_peak_rss() -> bool:
    """Reset the kernel's peak-RSS mark (Linux, so Android), where it allows it."""
    try:
        with open("/proc/self/clear_refs", "w") as refs:
            refs.write("5")
        return True
    except OSError:
        return False


class Engine:
    """The engine calls, sharing what the server shares between them."""

    def __init__(self, db_path: str):
        from ciq_autotune.store import Store
        self.db_path = db_path
        self.Store = Store
        self.products = {}
        self.projection = None

    def store(self):
        # Every piece reads query-only: no schema writes, no data writes.
        return self.Store.open_queryonly(self.db_path)


    def compute(self, name: str):
        from ciq_autotune.analyze import analyze
        from ciq_autotune.safety import _MIN_SUPPORTED_NIGHTS

        def analysis(store, window, pool):
            result = analyze(store, window_days=window, ignore_setting_changes=False,
                             pool_agreeing_basal_regimes=pool,
                             carb_entries=store.carb_entries(),
                             prompt_responses=store.prompt_responses())
            return {**result.to_dict(), "basal_support_floor": _MIN_SUPPORTED_NIGHTS}

        with self.store() as store:
            if name == "time-of-day 14/30/90":
                from ciq_autotune.explore_time_of_day import build_time_of_day_windows
                return build_time_of_day_windows(store)
            if name == "meal-size 14/30/90":
                from ciq_autotune.meal_size import build_meal_size_windows
                return build_meal_size_windows(store)
            if name == "insulin 14/30/90":
                from ciq_autotune.insulin_summary import build_insulin_windows
                return build_insulin_windows(store)
            if name.startswith("outcomes "):
                from ciq_autotune.outcomes import summarize_outcomes
                return summarize_outcomes(store, window_days=int(name.split()[1])).to_dict()
            if name == "analysis 30 pooled":
                value = analysis(store, 30, True)
                self.products["analysis"] = value
                return value
            if name == "scenarios 30":
                from ciq_autotune.analyzers.scenario import build_scenarios
                value = build_scenarios(store, window_days=30).to_dict()
                self.products["scenarios"] = value
                return value
            if name == "exposures 30":
                from ciq_autotune.explore_exposures import build_exposures
                value = build_exposures(store, window_days=30)
                self.products["exposures"] = value
                return value
            if name == "findings":
                from ciq_autotune.findings_projection import prepare_findings_projection
                from ciq_autotune.window_membership import WindowQuery
                projection = prepare_findings_projection(**self.products)
                self.projection = projection
                return projection.project(WindowQuery.whole_day(),
                                          analysis_generation="bench")
            if name == "guidance":
                from ciq_autotune.watched_change import (
                    active_watched_change, follow_up_admission, setting_acknowledgments)
                revision = store.input_data_revision()
                now = store.latest_data_instant() or datetime.now()
                admission = follow_up_admission(store, now=now)
                watch = active_watched_change(store, (), (), (), now=now)
                payload = self.projection.guidance(
                    active_watch=watch.to_dict() if watch is not None else None,
                    preferences=store.guidance_preferences(),
                    acknowledgments=setting_acknowledgments(store),
                    analysis_generation="bench")
                payload.update(input_revision=revision, admission=admission)
                return payload
            if name == "case files":
                from ciq_autotune.finding_case_file import prepare, queue_answers
                from ciq_autotune.window_membership import WindowQuery
                prepared = prepare(store, query=WindowQuery.whole_day(), version=0,
                                   analysis_generation="bench", **self.products)
                value = queue_answers(prepared)
                # The preparation's id is a fresh uuid4 on every run.
                text = json.dumps(value, default=str).replace(prepared.projection_id, "fp_bench")
                return json.loads(text)
            if name == "trials":
                from ciq_autotune.watched_change import review_trials
                return review_trials(store, now=store.latest_data_instant() or datetime.now())
            if name.startswith("analysis "):
                return analysis(store, int(name.split()[1]), False)
            if name == "navigator":
                from ciq_autotune.day_navigator import build_day_navigator
                latest = store.latest_data_instant()
                return build_day_navigator(store, latest.strftime("%Y-%m"))
            if name in ("latest day", "day before"):
                from ciq_autotune.analyzers.scenario import build_model_view
                from ciq_autotune.timeline import timeline
                last = store.cgm_day_bounds()[1]
                day = datetime.strptime(last, "%Y-%m-%d")
                if name == "day before":
                    day -= timedelta(days=1)
                return {"model_view": build_model_view(store, day.date()),
                        "timeline": timeline(store, day, day + timedelta(days=1))}
        raise KeyError(name)


HISTORY_PERIOD_DAYS = 42  # the synthetic file's span of glucose readings
_SEQ_STEP = 1_000_000


def repeat_history(store, copies: int) -> None:
    """Make the synthetic history ``copies`` times as long, on the copy only.

    The synthetic file holds 42 days, so its 90-day windows read the same days as
    its 30-day ones. Each extra copy is the same rows moved 42 days further back
    (and their pump sequence numbers moved below the originals'), which gives a
    longer history made only of synthetic rows. Deterministic, so the phone and
    the computer build the same file."""
    conn = store.conn
    first = conn.execute("SELECT min(t) FROM cgm_readings").fetchone()[0]
    for k in range(1, copies):
        shift = f"-{HISTORY_PERIOD_DAYS * k} days"
        offset = _SEQ_STEP * k
        conn.execute("INSERT INTO cgm_readings (t, bg, type) SELECT "
                     "strftime('%Y-%m-%d %H:%M:%S', t, ?), bg, type "
                     "FROM cgm_readings WHERE t >= ?", (shift, first))
        conn.execute("INSERT INTO basal_events (seq_num, t, delivery_type, duration_mins, "
                     "basal_rate, profile_basal_rate) SELECT seq_num - ?, "
                     "strftime('%Y-%m-%d %H:%M:%S', t, ?), delivery_type, duration_mins, "
                     "basal_rate, profile_basal_rate FROM basal_events WHERE seq_num > 0",
                     (offset, shift))
        bolus = [row[1] for row in conn.execute("PRAGMA table_info(bolus_events)")
                 if row[1] not in ("seq_num", "t", "completion_t")]
        rest = ", ".join(bolus)
        conn.execute(f"INSERT INTO bolus_events (seq_num, t, completion_t, {rest}) SELECT "
                     f"seq_num - ?, strftime('%Y-%m-%d %H:%M:%S', t, ?), "
                     f"CASE WHEN completion_t IS NULL THEN NULL ELSE "
                     f"strftime('%Y-%m-%d %H:%M:%S', completion_t, ?) END, {rest} "
                     f"FROM bolus_events WHERE seq_num > 0", (offset, shift, shift))
        settings = [row[1] for row in conn.execute("PRAGMA table_info(profile_settings)")
                    if row[1] != "captured_at"]
        rest = ", ".join(settings)
        conn.execute(f"INSERT INTO profile_settings (captured_at, {rest}) SELECT "
                     f"strftime('%Y-%m-%d %H:%M:%S', captured_at, ?), {rest} "
                     f"FROM profile_settings WHERE captured_at >= ?", (shift, first))
    conn.commit()


def prepare_copy(source: str, copy: str, copies: int = 1) -> str:
    """Copy the synthetic database and bring the copy to the engine's schema.

    The committed synthetic file can be older than the pinned engine's schema, so
    it is never opened itself: harmonic's QA recipe copies it to scratch and lets
    ``Store.open`` migrate the copy, and this does the same. Each pass starts from
    a fresh copy."""
    import shutil
    from ciq_autotune.store import Store
    for suffix in ("", "-wal", "-shm"):
        if os.path.exists(copy + suffix):
            os.remove(copy + suffix)
    shutil.copyfile(source, copy)
    with Store.open(copy) as store:
        if copies > 1:
            repeat_history(store, copies)
    return copy


def run_once(source: str, copy: str, *, memory: bool, copies: int = 1, log=print) -> list:
    """One pass over every piece, in roster order, on a fresh copy of ``source``.
    ``memory`` adds tracemalloc, which slows Python down, so a timing pass leaves
    it off."""
    engine = None
    rows = []
    for tab, name in (("all", "open and migrate copy"),) + PIECES:
        gc.collect()
        exact_rss = _reset_peak_rss()
        if memory:
            tracemalloc.start()
        started = time.perf_counter()
        cpu_started = time.process_time()
        if engine is None:
            engine = Engine(prepare_copy(source, copy, copies))
            value = None
        else:
            value = engine.compute(name)
        seconds = time.perf_counter() - started
        cpu = time.process_time() - cpu_started
        row = {"tab": tab, "piece": name, "seconds": round(seconds, 4),
               "cpu_seconds": round(cpu, 4), "peak_rss_kb": _peak_rss_kb(),
               "peak_rss_is_per_piece": exact_rss}
        if value is not None:
            row["sha256"] = _digest(value)
        if memory:
            row["python_peak_kb"] = tracemalloc.get_traced_memory()[1] // 1024
            tracemalloc.stop()
        rows.append(row)
        log(f"{tab:9} {name:22} {seconds:8.3f}s")
    return rows


def environment() -> dict:
    return {"python": platform.python_version(), "machine": platform.machine(),
            "system": platform.system(), "release": platform.release(),
            "sqlite": __import__("sqlite3").sqlite_version}


def compare(rows: list, reference: dict, copies: int) -> list:
    """Each row's verdict against the computer's answers."""
    for row in rows:
        expected = reference.get("answers", {}).get(str(copies), {}).get(row["piece"])
        if "sha256" in row:
            row["matches_computer"] = expected == row["sha256"] if expected else None
    return rows


def bench(source: str, work_dir: str, out_dir: str, runs: int,
          reference_path: str | None, copies: int = 1, log=print) -> dict:
    """The phone's entry point: one memory pass, then ``runs`` timing passes."""
    reference = {}
    if reference_path and os.path.exists(reference_path):
        with open(reference_path) as handle:
            reference = json.load(handle)
    log("Memory pass (tracemalloc on, times not used)")
    copy = os.path.join(work_dir, "bench-copy.sqlite")
    log(f"History: {HISTORY_PERIOD_DAYS * copies} days ({copies}x the synthetic file)")
    memory_rows = compare(run_once(source, copy, memory=True, copies=copies, log=log),
                          reference, copies)
    timing = []
    for index in range(runs):
        log(f"Timing pass {index + 1} of {runs}")
        timing.append(compare(run_once(source, copy, memory=False, copies=copies, log=log),
                              reference, copies))
    report = {"written_at": datetime.now().isoformat(timespec="seconds"),
              "history_days": HISTORY_PERIOD_DAYS * copies,
              "environment": environment(), "reference": reference.get("environment"),
              "engine": reference.get("engine"), "memory_pass": memory_rows,
              "timing_passes": timing}
    os.makedirs(out_dir, exist_ok=True)
    path = os.path.join(out_dir, f"engine-bench-{datetime.now():%Y%m%d-%H%M%S}.json")
    with open(path, "w") as handle:
        json.dump(report, handle, indent=1)
    report["path"] = path
    return report


def summary(report: dict) -> str:
    """The table the screen shows: median time over the timing passes."""
    passes = report["timing_passes"] or [report["memory_pass"]]
    memory = {row["piece"]: row for row in report["memory_pass"]}
    lines = [f"{report['history_days']} days of synthetic history",
             f"Python {report['environment']['python']} on {report['environment']['machine']}, "
             f"SQLite {report['environment']['sqlite']}",
             f"{len(report['timing_passes'])} timing passes; median seconds",
             f"{'piece':24}{'time':>8}{'py MiB':>8}{'rss MiB':>8}  same as computer"]
    total = 0.0
    mismatches = 0
    for tab, name in (("all", "open and migrate copy"),) + PIECES:
        times = sorted(p[i]["seconds"] for p in passes for i in range(len(p))
                       if p[i]["piece"] == name)
        median = times[len(times) // 2]
        total += median
        mem = memory[name]
        verdicts = {p[i]["matches_computer"] for p in passes + [report["memory_pass"]]
                    for i in range(len(p)) if p[i]["piece"] == name
                    and "matches_computer" in p[i]}
        verdicts.discard(None) if name == "open and migrate copy" else None
        verdict = ("-" if name == "open and migrate copy" else "yes" if verdicts == {True}
                   else "NO" if False in verdicts else "no reference")
        mismatches += verdict not in ("yes", "-")
        lines.append(f"{name:24}{median:8.2f}{mem.get('python_peak_kb', 0) / 1024:8.1f}"
                     f"{mem['peak_rss_kb'] / 1024:8.0f}  {verdict}")
    lines.append(f"{'all pieces':24}{total:8.2f}")
    lines.append("Every answer matches the computer." if mismatches == 0
                 else f"{mismatches} pieces do not match the computer.")
    lines.append(f"Written to {report.get('path', '-')}")
    return "\n".join(lines)


def run_for_app(source: str, work_dir: str, out_dir: str, runs: int,
                reference_path: str, copies: int, progress) -> str:
    """What the test screen calls: ``progress.line(text)`` gets each step."""
    def log(text):
        print(text)
        progress.line(text)
    report = bench(source, work_dir, out_dir, runs, reference_path, copies, log=log)
    text = summary(report)
    print(text)
    return text


def main(argv=None) -> int:
    import argparse
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--engine", required=True, help="directory holding ciq_autotune")
    parser.add_argument("--db", required=True)
    parser.add_argument("--reference", help="write the computer's answers here")
    parser.add_argument("--engine-ref", default="", help="the pinned engine commit")
    parser.add_argument("--copies", default="1,3",
                        help="history lengths for the reference, in copies of the file")
    parser.add_argument("--runs", type=int, default=0, help="timing passes after the reference")
    parser.add_argument("--out", help="write a full report here (with --runs)")
    args = parser.parse_args(argv)
    sys.path.insert(0, args.engine)
    import tempfile
    work = tempfile.mkdtemp(prefix="harmonic-bench-")
    copies = [int(item) for item in args.copies.split(",")]
    if args.reference:
        answers = {}
        for count in copies:
            rows = run_once(args.db, os.path.join(work, "bench-copy.sqlite"), memory=False,
                            copies=count)
            answers[str(count)] = {row["piece"]: row["sha256"] for row in rows
                                   if "sha256" in row}
        with open(args.reference, "w") as handle:
            json.dump({"environment": environment(), "engine": args.engine_ref,
                       "answers": answers}, handle, indent=1, sort_keys=True)
    if args.runs:
        for count in copies:
            report = bench(args.db, work, args.out or ".", args.runs, args.reference, count)
            print(summary(report))
    return 0


if __name__ == "__main__":
    sys.exit(main())
