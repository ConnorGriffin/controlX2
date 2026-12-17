"""One read of the whole glucose and basal history per computation pass.

The Overview's pieces, a day and an analysis each read the store's whole glucose
history (``Store.cgm_readings()``) and whole basal history (``Store.basal_events()``)
again, and each read turns every stored time back into a date, the costliest step
on the phone. While a pass is open, a whole-history read returns the list the
first one read, as long as the store's recorded-data revision is the same.

The revision is what makes this safe. Every write to the rows these read advances
it, and each derived answer reads inside a snapshot pinned to it
(``derived_artifacts``), so a read at the same revision returns the same rows. The
events are frozen; each caller gets its own copy of the list. Nothing is kept
once the pass closes.
"""

from __future__ import annotations

import threading
from contextlib import contextmanager

from ciq_autotune.store import Store

_original = {"cgm_readings": Store.cgm_readings, "basal_events": Store.basal_events}
_lock = threading.Lock()
_open = 0
_kept: dict = {}


def _shared(name):
    read = _original[name]

    def whole_or_ranged(store, start=None, end=None):
        if start is not None or end is not None or not _open:
            return read(store, start, end)
        key = (store.conn.execute("PRAGMA database_list").fetchone()[2], store.recorded_data_revision(), name)
        rows = _kept.get(key)
        if rows is None:
            rows = _kept[key] = read(store)
        return list(rows)

    whole_or_ranged.__doc__ = read.__doc__
    return whole_or_ranged


Store.cgm_readings = _shared("cgm_readings")
Store.basal_events = _shared("basal_events")


@contextmanager
def one_read():
    """Whole-history reads made until this closes share one read per revision."""
    global _open
    with _lock:
        _open += 1
    try:
        yield
    finally:
        with _lock:
            _open -= 1
            if not _open:
                _kept.clear()
