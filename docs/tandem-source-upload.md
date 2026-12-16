# Tandem Source upload

ControlX2 can upload the pump's history and settings to the owner's Tandem Source account in the
same shape as Tandem's web USB uploader. It is off by default and has no UI yet.

## How a session works

`TandemSourceUploadSession` (db, `sync/tandemsource/upload/`) makes the web uploader's calls in
order: identification, upload, liveness, transceive (repeated while the cloud sends more
exchanges), then status until progress 100 or an error code.

The cloud's script names USB opcodes. They are not pumpX2 Bluetooth opcodes, and several collide
with pump control commands (USB 152 is Bluetooth `FillCannulaRequest`). The session never sends a
script item to the pump. It answers each one itself:

* 152 (history): stored `HistoryLogItem`s, encoded by `UsbHistoryRecords`. Records missing from
  storage are fetched first with ControlX2's `HistoryLogFetcher`; if any are still missing the
  upload fails rather than send a gap.
* Settings opcodes: `UsbSettingsReplies`, built from read-only pump reads.
* Anything else: the opcode-123 "not supported" reply.

Every pump request goes through `UploadPumpReads`, which refuses any class not in
`UPLOAD_PUMP_READS`: the settings reads plus `PumpVersionRequest`, `TimeSinceResetRequest`,
`HistoryLogStatusRequest` and `HistoryLogRequest`. A unit test asserts each is a read-only,
unsigned `currentStatus` request that does not modify insulin delivery.

## Turning it on

`TandemSourceUploadWorker` (mobile) starts with the pump connection when the
`tandem-source-upload-enabled` pref is true, and runs once an hour. It signs in with the
`tandem-source-email` and `tandem-source-password` prefs. Nothing sets these yet.

## Dry run (debug builds)

The dry run makes no network call. It runs a session against a synthesized script of the same 20
exchanges as a recorded web upload, with live read-only pump reads and stored history, and writes
the upload and transceive request bodies as pretty JSON.

With ControlX2 running and the pump connected:

```sh
adb shell am broadcast -n com.jwoglom.controlx2/.sync.tandemsource.TandemSourceDryRunReceiver --ei records 50
adb logcat -s TandemSourceDryRun
adb exec-out run-as com.jwoglom.controlx2 cat files/tandem-source-dry-run/upload.json > upload.json
adb exec-out run-as com.jwoglom.controlx2 cat files/tandem-source-dry-run/transceive.json > transceive.json
```

`records` is how many of the newest stored records the history request asks for (default 50).
The files hold real pump data; keep them out of this repository.

## Unverified choices

Decide these before the first live upload:

* `usbPumpConnection.productId` / `vendorId` are sent empty
  (`TandemSourceUploadSession.UNVERIFIED_USB_PRODUCT_ID` / `UNVERIFIED_USB_VENDOR_ID`).
* `firstPumpEvent` is `HistoryLogStatusResponse.firstSequenceNum − 1` (theory).
* `pumpVersionInfo`: the software versions are sent as decimal strings; the CRCs, `pumpSnCode`
  and `timestamp` are sent as 0 (`PUMP_VERSION_INFO_NO_SOURCE`).
* The three transceive time strings use millisecond precision; `clientDateTimeWithOffSet` uses a
  `+hh:mm` offset.
* With no stored basal or type-81 record before a history batch, its first records' earlier-sequence
  field points at the record just before the batch.
* The EU Source host, the hourly cadence, and storing the password in plain shared preferences.
