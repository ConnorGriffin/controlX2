# Tandem Source upload

ControlX2 can upload the pump's history and settings to the owner's Tandem Source account in the
same shape as Tandem's web USB uploader. It is off by default; Harmonic's Tandem Source page, under
Settings, signs in and turns it on.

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

Settings → Tandem Source signs in. Harmonic checks the email and password with Tandem Source
before keeping them. Once they are kept, it turns the `tandem-source-upload-enabled` pref on and
uploads once. The page's Uploads switch sets the same pref, and turning it on uploads once too.
Signing out deletes the sign-in and turns the pref off.

`TandemSourceUploadWorker` (mobile) starts with the pump connection when the pref is true, and
runs once an hour. Each run signs in afresh and records in `TandemSourceLogin` when the upload went
through, or why it failed; the page and Settings show that. A refused password is deleted and
never tried again; nothing is uploaded until he signs in on the page.

`TandemSourceLogin` keeps the sign-in in the app's no-backup folder, excluded from backups and
device transfer as well:

* `tandem-source-password.bin`: the password, AES-GCM encrypted with a key in the Android Keystore
  (`harmonic-secrets`' `SealedFile`, the same code as the Dexcom sign-in).
* `tandem-source-account.json`: the email, a refused flag and the last upload's time and failure,
  in plain JSON, so the screens show them without decrypting anything.

The password is never logged, and a problem report removes both the email and the password from
the logs. A sign-in left in ControlX2's plain `tandem-source-email` / `tandem-source-password`
prefs by an older debug build is moved into this store and deleted from the prefs on first start.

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

## Choices, checked against the web uploader

Each line says what Tandem's web uploader sends, from the owner's recorded web upload and the
notes in the private `tandem-upload-discovery` repo (ledger entries named in brackets), and what
this code does. R6 is a no-network dry run that matched the recorded upload field by field; R7 is
one live upload by this code to the owner's own account, accepted and read back.

Settled:

* `usbPumpConnection.productId` / `vendorId`: the web uploader sends `"22336"` / `"1155"`
  (0x5740 / 0x0483, STMicroelectronics' virtual COM port) [R6]. Sent the same
  (`TandemSourceUploadSession.USB_PRODUCT_ID` / `USB_VENDOR_ID`).
* `firstPumpEvent`: the web uploader sends the pump's first retained sequence number, so record
  index 0 is the oldest retained record [R6, correcting U9]. Sent as
  `HistoryLogStatusResponse.firstSequenceNum`, not one below.
* `pumpVersionInfo`: the software versions are decimal strings NUL-padded to 16 characters, the
  revisions NUL-padded to 8, the three CRCs 0, and `timestamp` the pump clock when the version was
  read [R6]. Sent the same.
* Time strings: `browserTimeUtc` is UTC with milliseconds and `Z`, `pumpDateTime` is pump local
  time with milliseconds and no zone, and `clientDateTimeWithOffSet` has no milliseconds and a
  `+hh:mm` offset [R6]. Sent the same.
* The pump's clock is sent as the pump gives it, never moved onto the phone's: Tandem puts the
  pump's time beside the computer's and works out each event's real time itself
  (`estimatedDateTime`) [A1, U7]. The rest of the app moves pump times onto the phone's clock
  (`docs/adr/adr-86-pump-clock.md`); the upload alone does not.
* The upload POST carries `api-version: 2`; without it the cloud answers 400 [R7]. Sent.
* Host: every recorded and live upload went to `source.tandemdiabetes.com` [U1, R7]. The worker
  and the page use the US host only.
* Password storage: encrypted with the Android Keystore, above.

Still open:

* `pumpVersionInfo.pumpSnCode`: no Bluetooth read gives it, and it does not derive from the
  serial [R6]. It is read from the `tandem-source-pump-sn-code` pref, which nothing in the app
  sets, so it is sent as 0. Missing: whether R7's accepted upload sent 0 or the owner's value (R7
  does not say), and so whether the cloud checks it.
* Earlier-sequence field of each history record: it names the newest basal-delivery (279) or
  type-81 record before it in about 85% of the web uploader's records, and the record just before
  it in most of the rest [A7, R6]. This code uses the 279/81 rule and, with no such record stored
  before a batch, the record just before the batch. The cloud accepted R7's upload with that
  difference. Missing: the rule behind the other 15%.
* Cadence: the web uploader runs only when its user starts it, and Tandem's phone app uploads
  through a different path about three times every five minutes [M2]. So no first-party cadence
  exists for this API; hourly is our choice. Missing: whether Tandem Source objects to frequent
  uploads through this API.
* EU host: `TandemSourceEndpoints.EU`'s Source host is unverified; no EU upload has been seen.
  Nothing uses it.
