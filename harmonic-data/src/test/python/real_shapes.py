"""Writes the phone's test store: the engine's synthetic store, plus shapes real stores
hold that it lacks. Every test of the phone's data reads this store, so a shape added
here is one every test meets. Every row it adds is made up.

    python3 -m real_shapes <engine's synthetic harmonic.sqlite> <out harmonic.sqlite>

Run by Gradle (`:harmonic-data:testStore`) with the pinned engine on the path.
"""

import json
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


if __name__ == "__main__":
    write(sys.argv[1], sys.argv[2])
