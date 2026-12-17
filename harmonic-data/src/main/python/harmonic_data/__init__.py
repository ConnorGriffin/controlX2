"""Harmonic's data on the phone (issue #11).

Everything here writes and reads Harmonic's own SQLite store through the engine's
own code (``ciq_autotune.store.Store`` and ``ciq_autotune.tandemsource_map``), so
the phone keeps no second copy of the store's rules. See docs/adr/adr-11-phone-data.md.
"""
