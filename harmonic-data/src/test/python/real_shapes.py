"""Writes the phone's test store: the engine's synthetic store, plus shapes real stores
hold that it lacks. Every test of the phone's data reads this store, so a shape added
here is one every test meets. Every row it adds is made up.

    python3 -m real_shapes <engine's synthetic harmonic.sqlite> <out harmonic.sqlite>

Run by Gradle (`:harmonic-data:testStore`) with the pinned engine on the path.
"""

import json
from datetime import datetime, timedelta
import shutil
import sqlite3
import sys

from ciq_autotune.store import Store
from ciq_autotune.watched_change import reconcile_ingested_follow_up

# Day's latest day in the synthetic store, at a time with one reading of 120.4.
DISPUTED_AT = "2024-06-30 08:00:30"


def write(engine_store: str, out: str) -> None:
    shutil.copyfile(engine_store, out)
    with sqlite3.connect(out) as conn:
        hourly_captures(conn)
        # Two records for one five-minute slot that disagree: the engine withholds the
        # slot's value (ADR 519), so Day's answer holds a reading with a null value.
        conn.execute("INSERT INTO cgm_readings (t, bg, type) VALUES (?, 131.0, 'Synthetic lane EGV')", (DISPUTED_AT,))
    # The Trial the engine derives from the store's setting change, recorded without its
    # comparison context, as a record from before the engine kept one is: its comparison
    # is unavailable and serves no before or after view.
    with Store.open(out) as store:
        reconcile_ingested_follow_up(store)
    with sqlite3.connect(out) as conn:
        (kind, id_, record), = conn.execute("SELECT kind, id, record_json FROM follow_up_records WHERE kind = 'trial'")
        trial = json.loads(record)
        del trial["comparison_context"]
        conn.execute("UPDATE follow_up_records SET record_json = ? WHERE kind = ? AND id = ?", (json.dumps(trial), kind, id_))


def hourly_captures(conn) -> None:
    """The pump profile captured every hour, as the website's fetch captured it: a real
    store holds thousands of captures, nearly all the same as the one before. Each
    hour without a capture gets a copy of the capture in force then; the changes the
    store records are unchanged."""
    columns = [row[1] for row in conn.execute("PRAGMA table_info(profile_settings)") if row[1] != "captured_at"]
    rows = conn.execute(f"SELECT captured_at, {', '.join(columns)} FROM profile_settings ORDER BY captured_at").fetchall()
    taken = {row[0] for row in rows}
    (last,), = conn.execute("SELECT max(t) FROM cgm_readings")
    hour = datetime.fromisoformat(rows[0][0])
    end = datetime.fromisoformat(last)
    while hour <= end:
        at = hour.strftime("%Y-%m-%d %H:%M:%S")
        if at not in taken:
            in_force = [row for row in rows if row[0] == max(r[0] for r in rows if r[0] <= at)]
            conn.executemany(f"INSERT INTO profile_settings (captured_at, {', '.join(columns)}) "
                             f"VALUES ({', '.join('?' * (len(columns) + 1))})", [(at, *row[1:]) for row in in_force])
        hour += timedelta(hours=1)


if __name__ == "__main__":
    write(sys.argv[1], sys.argv[2])
