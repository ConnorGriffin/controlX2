# ADR 7 — Bolus requests: sent once, judged late, read back

2026-12-16. Issue #7 (A5). The rules come from the system spec's "Phone and watch messages" in `harmonichq/garmin`. This page records how the phone keeps them, in `harmonic-bolus` (`com.harmonichq.bolus.BolusRequests`). Every Harmonic bolus path uses it: the Bolus panel, the watch's messages, the notification.

## What can happen to a bolus

- A bolus goes to the pump at most once per request id, in tenths of a unit exactly as asked.
- `sent` only when the pump said it accepted the bolus. `notSent` only when the pump certainly did not get it. Anything else is `noAnswer`.
- One bolus at a time. A new bolus is refused while one is sending, running, unanswered, canceling or cancel-unanswered.
- A check reads the pump and never sends anything.

## Decisions

1. **Sixty seconds on two clocks.** A request's age is the phone's clock minus its `sentAt`. It is late when its age is over 60 seconds, or when `sentAt` is more than 10 seconds ahead of the phone's clock. A late bolus answers `notSent`, late carbs `notLogged`, a late cancel `cancelNoAnswer`.
   - Why 10 seconds ahead: the watch gives up after 70 seconds (rule 8). If its clock runs ahead of the phone's by up to 10 seconds, a request the phone still takes is at most 70 seconds old, so the phone never starts a bolus the watch has already shown as No answer.
   - A watch clock ahead by more than 10 seconds makes fresh requests refused, which shows at once as Not sent. A watch clock behind the phone's only shortens the 60 seconds. Garmin Connect sets the watch's clock from the phone, so in practice they agree within a second or two.
   - The phone judges the age twice: when the request arrives, and again just before the message that delivers insulin. A bolus that turns late while the pump grants permission is not sent, and the permission is handed back.
2. **Storage.** One append-only file, `files/harmonic-bolus/requests.log`, one line per write, flushed to disk before the next step runs. Every id is kept for good. A line cut off by a crash is dropped when the file is read again; its write never finished, so nothing acted on it. If the file cannot be read, Harmonic boluses stay off.
3. **The steps of a bolus, and a restart at each.**
   1. The request is stored as `sending` before the pump is asked anything.
   2. The pump grants permission and gives the bolus a number. With carbs, the carbs entry is sent first, as ControlX2's Bolus window does.
   3. The phone stores the pump's number and marks that the bolus message may now reach the pump, then sends it.
   4. The pump's answer is stored: `sent`, or `notSent` if it refused.

   A restart before step 3 leaves the bolus `notSent`: the message that delivers insulin was never sent. A restart after step 3 leaves it `noAnswer` until a check finds out. A restart after step 4 keeps the answer.
4. **Waiting for the pump.** Each message waits up to 10 seconds for its answer. A dropped connection ends the wait within a fifth of a second. Either way the answer is `noAnswer` once the bolus message may have gone, and `notSent` before.
5. **Check.** It reads the pump's current bolus and its last finished bolus.
   - A `noAnswer` bolus becomes `sent` if the pump is running it or finished it.
   - It becomes `notSent` if it is not running and the pump's last bolus has a lower number. The pump numbers boluses in order, so a bolus that had run would be the last one.
   - Otherwise it stays `noAnswer`.
   - A `sent` bolus reports `running`, and when it has finished, what was delivered. If the pump cannot be read, a sent bolus counts as still running, so Cancel stays offered and a new bolus waits.
6. **Cancel.**
   - A bolus the pump was never asked for is stopped on the phone and answers `canceled`, delivered 0.
   - Otherwise the phone asks the pump to cancel it, then reads the pump. `canceled` needs the pump to show the bolus stopped. Delivered is what the pump's last-bolus report says, in thousandths of a unit, exactly as the pump reports it.
   - If the pump has not reported it, delivered is left empty rather than guessed. The one exception is 0 for a bolus the pump shows never ran.
   - With no answer, or the bolus still running, the answer is `cancelNoAnswer`, and a cancel can be tried again.
   - A bolus the pump finished before the cancel answers `canceled` with everything delivered.
7. **A check or cancel naming a bolus the phone never got** records that bolus as `notSent`. If the bolus arrives later, it is not sent.
8. **The message the pump gets.**
   - Total = tenths × 100 milliunits.
   - Type is standard (FOOD2), plus FOOD1 with the whole amount as food when there are carbs.
   - Correction, blood sugar and insulin on board are all 0, because this layer has no calculator.
   - The Bolus panel's calculator (A4) may add the correction split and blood sugar later.
9. **The path to the pump is ControlX2's.**
   - Messages go through CommService's handler, and the bolus through ControlX2's signed bolus path. The phone writes a fresh signing secret into the same setting ControlX2's confirmation uses.
   - ControlX2's connection check and its "actions affecting insulin delivery" setting still stand in front of the pump, and this layer refuses up front when either is off.
   - ControlX2's phone confirmation is skipped for these requests, as decided. It stays for ControlX2's own screens.
10. **Ids** are any printable characters without spaces, up to 64. A request with another id is answered (`notSent`, `noAnswer`, `cancelNoAnswer` or `notLogged`) and not stored.
11. **Logged carbs** are stored in the same file, timed at their `sentAt`, for the engine's carb log to read.

## Open, for A6

The watch spec puts `delivered` in tenths of a unit. The pump reports thousandths, and a partial bolus can stop between tenths. This layer reports thousandths unchanged. The message layer must decide how to send it to the watch: round, or widen the spec.
