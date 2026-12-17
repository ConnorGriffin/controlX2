# The phone smoke test

`HarmonicSmokeTest` opens the real debug app on the engine's synthetic database and opens Now,
Overview, Day, Insights and Pump in turn. It waits until Overview, Day and Insights show the
engine's answers. It fails on a crash, on a screen that never shows its answers, and on any
error the engine logs (an answer that failed, or an engine that would not load).

Run it from the repo root:

```bash
./gradlew :mobile:phoneDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.harmonichq.android.HarmonicSmokeTest
```

Gradle downloads the emulator image (Pixel 6, API 34, Google ATD) on the first run, then starts
a headless emulator, runs the test and shuts the emulator down. No phone, emulator window or
person is needed. Results are in `mobile/build/outputs/androidTest-results/managedDevice/`.

Cost on an Apple-silicon Mac: about 30 s with the emulator image already downloaded. The first run on a machine also downloads the image once, which took about 1.5 minutes here.
