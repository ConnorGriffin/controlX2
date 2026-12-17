# Harmonic for Android

This repo is a fork of [ControlX2](https://github.com/jwoglom/controlX2) that is becoming Harmonic's phone app.
The system spec is [`docs/system-spec.md` in harmonichq/garmin](https://github.com/harmonichq/garmin/blob/main/docs/system-spec.md). The design is [`docs/design/harmonic-app.md`](design/harmonic-app.md).

## Staying compatible with ControlX2

- Harmonic's screens, storage and watch link live in new modules and packages under `com.harmonichq`. Change ControlX2's files only to connect to them, in as few lines as possible.
- Keep ControlX2's package names, folders and module names. What the user sees is Harmonic: the app name, the icon and the application ID.
- Do not reformat, rename or tidy ControlX2's files.
- Their updates come in as their own pull request that merges `upstream/main`, with no other change in it. Merge it with a merge commit, never a squash, so Git remembers what has been taken.
- A fix for a ControlX2 bug starts on a branch cut from `upstream/main`, with nothing of Harmonic's in it. That branch is offered to ControlX2 and merged here. A fix to pump messages belongs in PumpX2 and works the same way.
- Nothing is sent to ControlX2 or PumpX2 without Connor's go-ahead.

## Never in this repo

Real glucose, insulin, carb or account data; passwords or tokens; pump serial numbers; signing keys other than the shared `debug.keystore`. Tandem's app or its decompiled code. Every reading in a test or picture is made up.

## Working rules

- Agents use an emulator, made-up data and a fake pump. They never install on Connor's phone, pair with a real pump, or send anything to one.
- To test with the watch, link the emulator to the Connect IQ simulator: [`docs/watch-simulator.md`](watch-simulator.md).
- The coordinator reviews and merges. Steps only Connor can do are listed in the spec.
