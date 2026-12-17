# Reading Dexcom on the phone

2026-12-16, for issue 4 (A2). Harmonic reads live glucose from the Dexcom G7 app's ongoing notification, on the phone, with no internet. Dexcom's cloud is the fallback and is not built.

Each fact below is marked **confirmed**, with the page that says it, or **guess**.

## What others found

### The notification
- xDrip+ ("companion app" mode, `UiBasedCollector`) and AAPS ("Notification Reader") both read the official Dexcom app's notification. Confirmed: [xDrip+ UiBasedCollector](https://github.com/NightscoutFoundation/xDrip/blob/master/app/src/main/java/com/eveningoutpost/dexdrip/services/UiBasedCollector.java), [AAPS, Dexcom G7](https://androidaps.readthedocs.io/en/latest/CompatibleCgms/DexcomG7.html).
- xDrip+ accepts these packages: `com.dexcom.g7`, `com.dexcom.g6`, `com.dexcom.g6.region1.mmol` to `region11`, `com.dexcom.dexcomone`, `com.dexcom.stelo` and `com.dexcom.d1plus`. Confirmed: xDrip+ source above.
- For G6 and G7, xDrip+ reads only the ongoing notification. That skips alerts, which can also carry a number. Confirmed: xDrip+ source above.
- xDrip+ draws the notification's custom layout into a view tree and collects every visible text view. Exactly one of them must read as a number, or the notification is dropped. With no custom layout it reads the title. Confirmed: xDrip+ source above.
- The number may sit beside its unit, arrow characters, a no-break space, or ≤ and ≥. xDrip+ strips them before reading. Confirmed: xDrip+ source above.
- LOW, HIGH and "---" do not parse, and xDrip+ and AAPS both skip them. Values outside 40 to 405 mg/dL are rejected. Confirmed: both sources above.
- Units: a decimal number, or text containing "mmol", is mmol/L. Confirmed: xDrip+ source above. AAPS warns that the two apps' units must match. Confirmed: AAPS page.
- The notification carries no arrow that can be read, no sensor time and no backfill. xDrip+ and AAPS each work out the trend themselves and stamp each reading with its arrival time. Confirmed: both sources above.
- Guess: Dexcom draws the arrow as an image. Its content description may name the trend; a recorded layout from Connor's phone will show whether it does.
- The unpatched G7 app sends no broadcast that other apps can read; that is a guess, since no source lists one. The only broadcasting Dexcom app found is BYODA, a patched G7 app that replaces the official one. Confirmed: AAPS page.
- Juggluco talks to the G7 over Bluetooth instead of reading the notification. Confirmed: [Juggluco](https://sourceforge.net/projects/juggluco/).

### What breaks it
- Silencing or hiding the Dexcom app's notifications. Confirmed: AAPS page. Dexcom says turning its notifications off loses alerts. Confirmed: [Dexcom, recommended G7 Android settings](https://www.dexcom.com/en-ca/faqs/g7/recommended-dexcom-g7-android-smartphone-settings).
- The Dexcom app losing its sensor connection or being stopped.
- Guess: a Dexcom update that adds a second number to the layout, such as a time, or moves the reading out of the layout. The layout recorder exists to catch this.
- Android 13 and later can grey out notification access for a sideloaded app as a "restricted setting" until it is allowed in the app's info page. Confirmed: AAPS page. Guess: an app installed with `adb` is not restricted.
- Android 15 redacts notifications for untrusted listeners only when it detects a one-time code. Confirmed: [Android 15 changes](https://developer.android.com/about/versions/15/behavior-changes-all). Guess: a glucose number does not trigger it.

### Android and Samsung battery rules
- A listener gets nothing after `onListenerDisconnected` and may only call `requestRebind`. On connecting it can read the notifications already showing. Confirmed: [NotificationListenerService](https://developer.android.com/reference/android/service/notification/NotificationListenerService).
- Doze suspends network, wakelocks, jobs and ordinary alarms. Confirmed: [Doze](https://developer.android.com/training/monitoring-device-state/doze-standby). That matters for the cloud fallback. Guess: it does not delay a listener's callbacks, which arrive when the Dexcom app posts.
- Dexcom tells users to turn off battery optimization, Adaptive Battery and "Put unused apps to sleep" for its app. Confirmed: Dexcom page above.
- Samsung, Settings > Battery and device care > Battery > Background usage limits, holds "Put unused apps to sleep", Sleeping apps, Deep sleeping apps and Never sleeping apps. Confirmed: [Samsung support](https://www.samsung.com/us/support/answer/ANS00088422/).
- Samsung restricts jobs, alarms and foreground services for sleeping apps. Deep sleeping apps run only while open, notifications included. Never sleeping apps are exempt. Confirmed: [Samsung app management](https://developer.samsung.com/mobile/app-management.html).
- That Samsung page also gives an intent that opens these lists, used by the test screen. Confirmed: same page.
- Guess: both the Dexcom app and Harmonic belong on Never sleeping apps.

## What was built
- Module `harmonic-glucose`, package `com.harmonichq.glucose`.
- `GlucoseFeed` is the one interface for the current reading and the ones before it: `latest()`, `since(time)`, and `changes`, which updates as readings arrive. `Glucose.feed(context)` returns it. Each reading has its time, mg/dL, trend, a LOW or HIGH flag, and its source.
- `DexcomListener` is the notification listener. It reads the custom layout and the text extras of every `com.dexcom.*` notification and passes them to the parser.
- The parser follows the rules above. It takes only ongoing notifications and exactly one number. It reads mmol/L when the number has a decimal or the text says mmol, and converts to mg/dL.
- The parser reads LOW and HIGH as readings at 40 and 400, flagged as past the sensor's limit. Guess: Dexcom's notification prints the words LOW and HIGH.
- The parser treats "---" as no reading. Anything else is unreadable.
- Readings are stored in a small database on the phone, at the time the notification arrived.
- A notification posted again less than four minutes after the newest reading is a repeat when the value matches. When the value differs, it replaces the stored reading.
- The trend is worked out from the reading up to eleven minutes before, by Dexcom's arrow rates: under 1 mg/dL a minute is flat, 1 to 2 is 45°, 2 to 3 is single, over 3 is double. A gap or a LOW or HIGH leaves the trend unknown.
- Dexcom's own arrow uses its filtered data, so ours can differ from the Dexcom app's.
- The test screen shows the last reading and its age, and the readings counted over the last 24 hours against those expected (288 for a full day). It also shows the longest gap, counting up to now.
- It shows the last Dexcom notification and what it said, and how many were unreadable.
- It shows whether notification access and an unrestricted battery are set, each with a button to the Android page. A third button opens Samsung's Never sleeping list.
- With "Record unreadable layouts" on, each unreadable notification's layout is saved with every digit replaced by `#`. "Record now" saves whatever Dexcom notification is showing. Share sends them as text. The last 20 are kept.
- `harmonic-dexcom-test` is the module on its own as an app, application ID `com.harmonichq.dexcomtest`. It installs beside ControlX2 and holds no pump code.
- `harmonic-dexcom-standin` is an emulator-only app that posts a notification shaped like Dexcom's, with made-up numbers. It uses its own package name, which debug builds of the reader accept.

## Found on the emulator
- Android 16 (API 37) emulator, with the stand-in posting made-up readings.
- A notification posted while the listener runs is read, through the real listener and the real layout inflation.
- A notification already showing when the listener connects failed to draw with "Resource ID ... is not valid". That happens after an install, a restart or a reboot, and lost the first reading.
- Drawing the layout with the posting app's own context fixed it. On Android 11 and later that needs the Dexcom packages listed as visible in the manifest.
- Readings five minutes apart were counted, the trend was worked out, a repost was dropped, and a changed value within four minutes replaced the stored one.
- mmol/L was converted. "---" read as no reading. Two numbers were unreadable and were recorded with their digits masked.

## Dexcom's cloud, when needed
A cloud poller would sit behind the same `GlucoseFeed` and turn each Share entry into a reading with source `CLOUD`. Share entries carry the sensor's own time and trend.

A reading seen both ways arrives within four minutes, so the store keeps one. Filling a gap after the fact needs one addition: storing a reading older than the newest when nothing stored sits within four minutes of it.

The poller needs internet and runs under Doze's limits, which is why it is the fallback. It also needs Connor's Dexcom account, which the app has no place for yet.
