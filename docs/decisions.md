# Decision log — CréneauLibre

Newest first. Each entry says what was decided and why. One entry per choice settled by empirical research. Keep it short.

## Template

```
## YYYY-MM-DD — Short Title

- Question:
- Options: A / B
- Measurement: (against project-goals, with numbers)
- Choice:
- Why:
- Proof: (command, test, screenshot, video)
```

## Entries

## 2027-01-02 — Backend healthcheck 180 s, and watch paths per service

- Question: on 2027-01-02 the backend deployment `e395233d` (commit `3877d62`, PR #32, frontend only) failed the Railway healthcheck by about 1 second. Spring was ready after 60.2 s of process time; `healthcheckTimeout` was 60 in `backend/railway.json`. A frontend-only commit also redeployed the backend.
- Measurement: 2027-01-02, Eastern Time. Flyway stayed under 1 s. The slowdown was JVM start, Hibernate and bean initialization. Resources were not saturated.

  | Deploy | Time | Spring | Process |
  | --- | --- | --- | --- |
  | `611547ba` | 00:31 | 14.2 s | 15.7 s |
  | #26 | 09:30 | 18.3 s | 19.5 s |
  | #29 | 09:51 | 42.3 s | 49.0 s |
  | #32 (`e395233d`) | 10:18 | 47.9 s | 60.2 s, failed |

- Choice: `healthcheckTimeout` 180 on the backend only. Watch paths `/backend/**` and `/frontend/**`.
- Why: 180 s covers the measured 60.2 s start with margin. Watch paths are gitignore-style and stay relative to the repository root when Root Directory is set ([build configuration](https://docs.railway.com/builds/build-configuration), [monorepo](https://docs.railway.com/deployments/monorepo)). `/backend/**` and `/frontend/**` include each service's `railway.json`. A PR that touches both folders redeploys both services.
- Proof: `backend/railway.json`, `frontend/railway.json`, `docs/DEPLOYMENT.md`.

## 2027-01-01 — Delivery tracking on screen: 30 minutes, started again by each wave

- Question: QA found that the tracking shown to the clinic froze after 2 minutes, whereas the API keeps trying a message again. How long, and how often, should the page read the deliveries of a slot?
- Source: the backend measurements in PR #23, entry "Maximum notification delivery duration (with retries)" of its `docs/decisions.md`. The numbers are repeated here: a send takes at most about 11 minutes (10 min 58 s) without `Retry-After`, about 22 minutes (21 min 35 s) with `Retry-After`, and never goes past the offer deadline, 30 minutes by default.
- Options:
  - A / every 5 seconds for 30 minutes: 360 reads for each slot left open.
  - B / every 5 seconds for 2 minutes, then every 30 seconds until 10 minutes, then every 60 seconds until 30 minutes: about 59 reads.
- Measurement: reads counted from the schedule, not measured in production.
- Choice: B.
- Why: what is final quickly shows at once, and a later retry within 30 or 60 seconds, for a sixth of the reads. 30 minutes cover the longest send, up to the offer deadline.
- **The schedule** (`useSlotDeliveries`):
  - The window is counted from its first successful read, hidden time included. Reads go on only while something is in progress: a `PENDING` message, or an SMS that is `SENT`. An email that is `SENT` is final, and so is an unknown status.
  - Every 5 seconds during the first 2 minutes, every 30 seconds until 10 minutes, then every 60 seconds until 30 minutes.
  - No read while the tab is hidden, nor while a delayed read of the dashboard is coming.
  - If something is still in progress after 30 minutes, the page says that the tracking is paused, with « Actualiser » to start it again. If everything is final, it just stops. Neither « Suivi mis en pause » nor « Actualiser » is shown once every item is final, or after a 404.
- **The restart rule** (product decision after the QA GO at 56806ae):
  - The start of the window is kept across a new version and across failed reads. A new version still reads the deliveries at once, even while paused: when the status of the slot changes, when the whole dashboard is read again, or when the offers received change. After the pause, this one read is how a new wave is discovered. Offers that could not be read change nothing.
  - A new window of 30 minutes opens only in two cases: a successful read brings at least one notification id not seen before in this open panel (a new wave), or the user clicks « Actualiser » after the pause. The ids seen are kept in a ref. If the first answers were empty, the first ids that arrive later also open a window; when no window is active, the first non-empty set of ids is new. A version change without new ids, a failure, and « Réessayer » never open a new window.
  - Why: an offer lasts 30 minutes, so the next wave often arrives after the window has closed. Without this, the view stayed on « 1 en attente » and « Suivi mis en pause », and never showed the failure of the first wave nor the new sends.
  - At most 10 windows per open panel, the first one included. Manual « Actualiser » clicks count toward these 10 windows: each one uses one window, which a new wave can then no longer use. One manual refresh counts once, even if its answer brings new ids. If every read after a manual refresh fails until the end of that window, a later new wave still opens a new window. After 10 windows, a new wave no longer opens a window: the normal pause, with « Actualiser », stays. The user can still start another window with « Actualiser ».
  - Until a read succeeds, the window starts at its first read, so failed reads always have an end. No automatic read (poll, retry, or read caused by a version change during the window) is scheduled after the end of the window, even during a Retry-After wait: the pause is said on time, without that read. The user's own « Actualiser » or « Réessayer » still reads once.
  - Before the pause, « Réessayer » reads at once, even during a Retry-After wait, and the window goes on.
- **A busy API** (`503 SERVICE_BUSY` or `429`) is read again once, after its `Retry-After`, or 30 seconds after a `429` without one. The reads of the dashboard and of the offers hold for the same delay after a `429`. An action is never repeated. A restart does not shorten that wait, unless the user asks for it.
- Proof: `DeliveryStatus.test.tsx`.

## 2027-01-01 — An unsubscription that waits is answered 202, "recorded", not 503

- Question: behind a row of an unknown type, the unsubscribe link answered `503 SERVICE_BUSY`, "try again in a few seconds". But the unsubscription is recorded, the emails are already refused, and only an administrator can unblock the row: trying again is useless. What should the patient see?
- Options: A / `200` with a third state, which a client can take for "done". B / keep the `503`. C / `202` with a code of its own, `UNSUBSCRIBE_RECORDED_PENDING`.
- Choice: C, with the texts approved by Arpan. It replaces the `503` of the entry "An unknown request is never shown as an unsubscription" below, whose other rules are unchanged.
  - **Two conditions, both checked**: the `UNSUBSCRIBE` row is in the inbox, read again after its commit; and the emails are refused, asked to `ContactOptOuts#pendingStatus`, which the gate itself asks right before each email, rather than deduced from the unknown row. If a future version changed what an unknown row blocks, the patient would get a `503`, not a false promise.
  - Anything else is a `503 SERVICE_BUSY`, as before: the `INSERT` fails, or one of these two reads does. Only the first is an `UNSUBSCRIBE_NOT_RECORDED`.
  - `POST`: the second check is a step of its own under the same `OptOutDeadline`. As a second statement of the previous step, it would have made the worst case 14 seconds instead of 13.
  - `GET`, read-only: `202` if an unsubscription already waits. With the unknown row only, still `200` and `false`, so the form: the emails are refused, but the patient asked for nothing, and "recorded" would be false.
  - Body `{ code, message }`, in French like all the messages of the API; the frontend has its own texts, by code. No `clinicName`: the approved text does not name the clinic.
- What is left: a frontend that does not know the `202` shows the `POST` as done, since it is a success, and the form for the `GET`. The frontend has to be deployed first, or with it. For the mail software that calls the link by itself, a `2xx` is a success, which it is.
- Proof: `UnsubscribeRecordedApiTest`, whose `#whileTheUnsubscriptionWaitsNoEmailOfTheClinicLeaves` sends through the gate to a provider that receives nothing; `PublicUnsubscribeApiTest#anUnsubscriptionBehindAnUnknownRequestIsRecordedButNotShownAsDone`; `PublicUnsubscribeServiceTest`. Bugs planted on purpose, all caught, among others: refusal not checked (for the `GET` only, the `POST` only, or both), gate that ignores the unknown row, unknown row alone said to be recorded, failed `INSERT` or failed read answered `202`, pending said to be done.

## 2027-01-01 — A repeated unsubscription stays a second row

- Question: a patient who clicks "unsubscribe" again adds another row to `inbound_opt_outs`, above all behind an unknown row, where the page answers "service busy" and offers to try again. Should the second one be skipped if the same contact already has a pending one in the same clinic?
- Options:
  - A / read the inbox, then the plain `INSERT` if nothing is found. Safe under concurrency: a pending row is only deleted once it is applied, nothing cancels an unsubscription, and two requests at once add two rows. But a second statement: each one can take a whole second of the last attempt, so the worst case goes from 13 to 14 seconds, for a limit of 15. And a failure of that read would prevent the `INSERT`.
  - B / one conditional `INSERT ... SELECT ... WHERE NOT EXISTS`. It needs the binary comparison of `findDue`, since MySQL finds `marie@` and `marié@` equal: a mistake there loses the opt-out of another patient.
  - C / keep the plain `INSERT`.
- Choice: C. Receiving an opt-out stays a single `INSERT`, without any read, lock nor condition: it is the guarantee of rule 2, and A and B put a way to lose an opt-out in front of it, to save rows that do no harm.
- What a duplicate costs: a row, deleted as soon as it is applied, 20 per minute, per link and per instance of the backend at most (`RateLimiter` counts in memory). It changes neither the date of the first request, which is the evidence, nor the audit log. Behind an unknown row, they all wait. Once it is corrected, a run applies them one after the other, but starts no other request after 5 seconds (`OptOutInboxJob.MAX_RUN`): the next runs apply the rest. They only make the `count` of `OPT_OUT_DELAYED` higher, which counts requests, not patients.
- Proof: `OptOutInboxTest#aRepeatedUnsubscriptionChangesNothingMore`, with five requests at once, with and without an unknown row before them.

**The other points of the same review:**

- **`OPT_OUT_DELAYED` is counted on the channel of the contact**, like `OPT_OUT_NOT_APPLIED`: an unknown row about an email was counted in `SMS`. `InboundOptOuts#findReceivedBefore` now groups by contact (an `@`, or none at all, is an email) rather than by type. `OptOutInboxTest#aRequestOfAnUnknownTypeThatWaitsForTooLongIsReportedOnTheChannelOfItsContact`.
- **A `START` after an unknown row about a phone does not enable the SMS again**: this was already so, but no test failed if the gate took the unknown row for an ordinary opt-out, which a `START` cancels. `OptOutInboxTest#aStartNeverCancelsAnUnknownTypeAboutAPhone`.
- **Rollback, while the allowed origins are closed** (`docs/DEPLOYMENT.md`, section 7): the unsubscribe page is refused, but the one-click link works, since the CORS filter only looks at the requests that have an `Origin`. Tried on the previous version (`454e9dc`) with `https://closed.invalid`, and kept as `PublicUnsubscribeApiTest#theOneClickLinkDoesNotDependOnTheAllowedOriginsButThePageDoes`.

## 2027-01-01 — An unknown request is never shown as an unsubscription, and stays in its clinic

- Question: a row of an unknown `type` in `inbound_opt_outs` made the unsubscribe page say "done" to a patient who had not unsubscribed, or whose unsubscription could not be applied. And it blocked its email in all the clinics, whatever its `clinic_id`.
- Options for the answer: A / `200` with a third state. The page shows any successful `POST` as done, whatever its body: silent without a change of the frontend. B / a new error code. The page would show its generic error, "check your connection", which is wrong. C / `503 SERVICE_BUSY`, which it already shows in French and in English, with a button to try again.
- Choice: C (`UnsubscriptionNotConfirmedException`). What is left: the text says "in a few seconds", whereas an administrator has to handle the row.
  - `POST`: the unsubscription is committed first, then the inbox is read, without any lock. If it waits behind an unknown row: `503`. A failure of that read is a `503` too, and not an `UNSUBSCRIBE_NOT_RECORDED`, since it is recorded.
  - `GET`: `503` in the same case. With an unknown row only, `false`, which is the truth: an error would hide the button, and the patient could not unsubscribe. An unsubscription received before the unknown row, or already applied, is done.
- **Scope of an unknown row**: an email with a clinic, that clinic only. An email **without** a clinic, all of them: when in doubt, nothing is sent. A phone number, all of them, even if a clinic is written in the row: that is the scope of a `STOP`, and the clinics share one number.
- `InboundOptOuts#findDue` follows the same scope: what waits behind an unknown row is not claimed in vain every second. `OPT_OUT_NOT_APPLIED` is reported on the channel of the contact, no longer guessed from `clinic_id`.
- A row corrected by hand may have no `entry_id`: it made `ContactOptOuts#tryApply` fail. It now applies to the entries of the email.
- **Procedures** (`docs/DEPLOYMENT.md`, section 7): applying a row by hand starts with `@type`, which held the unknown value and made every `UPDATE` change nothing. The rollback keeps the sendings of the previous version disabled until the webhook receives the replies again **and** those received before are applied. Its existing settings are enough: provider URLs in `.invalid`, no expiration task, no allowed browser origin. Removing the Twilio credentials instead would make it refuse the signature of every `STOP`.
- Proof: `OptOutInboxTest#anUnknownType...`, `PublicUnsubscribeApiTest#anUnsubscriptionBehindAnUnknownRequestIsRecordedButNotShownAsDone`, `#anUnknownRequestInAnotherClinicChangesNothing`, `#anUnsubscriptionBeforeAnUnknownRequestIsDone`, `#anUnknownRequestOfAnEntryWithoutAnEmailIsNotAnUnsubscription`, `PublicUnsubscribeServiceTest`. SQL of the procedure run on MySQL 9.7.4 with fictitious data, and the settings of the rollback tried on the previous version (`454e9dc`): both providers fail, a signed `STOP` is applied.

## 2027-01-01 — At the same microsecond, the opt-out stays; an unknown type is reported

- QA found that a `START` received at the same microsecond as the last opt-out cancelled it if its id was higher. An `INSERT` that is tried again gets a higher id, so the id does not tell the order of the patient. This replaces the tie-breaking of the entry below.
- A `START` only applies if its `received_at` is **strictly later** than the last opt-out. The gate that reads the pending inbox (`InboundOptOuts#pendingOptOut`) follows the same rule, against the last pending opt-out. The worker still reads the rows in the order (`received_at`, `id`), which only determines the sequence of processing: whichever comes first, two requests of the same microsecond leave an opt-out in place. Emails still have no resubscription.
- A row of an unknown `type` is reported as ERROR `OPT_OUT_NOT_APPLIED`, with its id only, and in the grouped alert, once per lease. It stays in the inbox, not processed, for inspection, and is not purged. The other contacts are applied. The later requests of the same contact wait behind it, and its contact receives no message.
- Rollback: the `STOP` replies are recovered from 10 minutes before `T0`, and the last recovery is done before the traffic is reopened.

## 2027-01-01 — A late `START` never cancels a later `STOP`

- Question: QA gave its GO for the send retries, with a hole in rule 2. A `START` whose `INSERT` is tried again for seconds can arrive in the inbox after a later `STOP` was applied and deleted. It then re-enabled the SMS. What should a `START` be compared with?
- Options:
  - A / `sms_opted_out_at`. It is in seconds, and keeps the date of the **first** `STOP`, which is the evidence of the opt-out (`TwilioWebhookApiTest#aSecondStopKeepsTheFirstDate`). After `STOP` at 10:00 and at 10:10, a `START` of 10:05 would still cancel both.
  - B / replace that date at each `STOP`. It loses the evidence, and two opt-outs in the same second still cannot be ordered.
  - C / keep, next to it, the order of the last opt-out: `received_at`, to the microsecond, and the id of its row in the inbox.
- Choice: C, two nullable columns of `waitlist_entries` (`sms_last_opt_out_at`, `sms_last_opt_out_id`), added to `V9`, which is not in production yet. The same order as in the inbox, so the gate says the same before a request is applied and after. Nothing in them comes from the contact.
- **The rule** (`WaitlistEntry#isSmsOptOutBefore`): a `START` only applies if it comes after the last opt-out of **all** the entries of the number. Otherwise it changes none of them, and is deleted from the inbox like the others.
  - **When in doubt, the opt-out stays.** If only its second is known (written by the previous version, or by hand), the `START` must come in a later second. The price: a patient who replies `STOP` then `START` within that second must reply `START` again.
  - An ignored `START` is a WARN `OPT_IN_IGNORED` with the id of its row only. No audit event: nothing changes for the clinics, and the others must not learn of it.
  - An entry created after the `STOP` now gets the dates of the `STOP`, not its own. Otherwise, a `START` received between the two would be ignored.
- **The opt-out of a `21610`** is in the same columns, and has no date of its own: same rule.
- **Emails: there is no such path.** Nothing in the application cancels an unsubscription: `UNSUBSCRIBE` is the only request about an email, and nothing sets `email_unsubscribed_at` back to `NULL`. `OptOutInboxTest#aStartNeverCancelsAnUnsubscription` fails if a type of request is added for it: it would need the same rule, per clinic.
- What is left: a `STOP` recorded late, after a later `START` was applied, opts the patient out again. It is the safe side. And `received_at` comes from the clock of each instance.

**The other points of the same review:**

- **The `INSERT` of an unsubscription respects the deadline**: its first attempt was made whatever the time that the search of the token had taken, and could end about 18 seconds after the request. Now, no step starts less than 3 seconds before the end, not even the first time. The worst case is really 13 seconds.
- **A request that waits for more than 5 minutes is reported** (`OPT_OUT_INBOX_ALERT_AFTER`): ERROR `OPT_OUT_DELAYED` with the channel, the count and the oldest id, and the grouped alert, once per channel and per 5 minutes. `OPT_OUT_NOT_APPLIED` only covers the failures, not a contact that is always busy. The WARN with the same code still means that one request was put off once. 5 minutes: ten times the lease, after which another instance has taken over.
- **A contact that is blocked no longer delays the others.** Two causes:
  - 200 rows of one contact, whose first one was claimed by an instance that had stopped, filled the run although none could be applied. `InboundOptOuts#findDue` now only returns the next request of each contact, and nothing if it is claimed. Once it is applied, the task goes on with the next one of the same contact: the order per contact is unchanged.
  - Each contact whose entries are locked takes 1 second of a run of 5: the same five came first at each run. A run now starts after the last contact that the previous one tried, and goes round.
- **A `21610` that cannot be recorded is alerted** (`CARRIER_OPT_OUT_NOT_RECORDED`). `TWILIO_21610` itself is not, so only the logs said so.
- **Any refusal of the database is a 503 for an opt-out** (`OptOutNotRecordedException`): missing table, full disk, refused value. It was a 500, or a 409 as if the request were wrong. Not tried again, and still reported by type only. A bug of the application stays a 500. Twilio sees an error in both cases ([11200](https://www.twilio.com/docs/api/errors/11200)).
- **Rollback**: no flag to refuse the sendings. Options: A / such a flag, off by default. B / cut the public traffic only, and let the worker run.
  - Choice: B. What fills the inbox is the replies, which a flag on the sendings does not stop, and the messages of the new version are safe, since it reads the inbox before each one. A flag would also need a new deployment to change, and the previous version would not know it. The replies received meanwhile are read from Twilio: `docs/DEPLOYMENT.md`, section 7.
- Proof: `OptOutInboxTest`, `OptOutDeadlineTest`, `StopUnderSaturationTest`, `NativeProvidersTest`, `OpsAlertServiceTest`, `ApplicationSettingsTest`, `SchemaMigrationTest#v9AddsTheOrderOfTheLastSmsOptOut`. Whole suite: 1980 tests, 0 failures, 0 skipped, on H2 and MySQL 9.7.4 (not run locally on MySQL 8). `V8` to `V9` and the SQL of the rollback rehearsed on MySQL 9.7.4 with fictitious data, and the previous version started on a `V9` database. Bugs planted on purpose, all caught: comparison of the `START` removed, made with the first `STOP`, or favourable to the `START` when in doubt; deadline not checked before a first attempt; late requests not reported; rows of a claimed contact read again; each run starting from the first contact; alert of the `21610` removed; refusal of the database thrown as is.

## 2027-01-01 — An opt-out is received at once, and applied afterwards

- Question: QA sent two messages in a loop to one contact, each holding its lock for 350 ms, and a `STOP` meanwhile. The `STOP` was never recorded: 503 after 9 seconds, 28 messages before the answer and 5 after it. A `STOP` asked for the lock every 100 ms without waiting, whereas the messages queued for it in the database, and always came first. How can a `STOP` never lose, whatever is being sent?
- Options:
  - A / make the `STOP` wait in the database, in the same queue. It holds a connection for as long: 18 replies take the whole pool, which is why the previous version gave it up. And it still waits for every call ahead.
  - B / a mark "a STOP is waiting" that the messages respect. The mark has to be durable, committed without the lock, and removed by somebody: this is C, without its content.
  - C / an inbox: receiving an opt-out only adds a row, without any lock, and a task applies it to the entries.
- Choice: C, the table `inbound_opt_outs`, added to `V9`, which is not in production yet.
- **Receiving** (`InboundOptOuts`): the Twilio webhook, the unsubscribe link and `21610` do one `INSERT`, committed before the answer. The answers are unchanged. An invalid number adds nothing: no message can be sent to it. `GET` of the unsubscribe link says `emailUnsubscribed: true` from the `INSERT` on.
- **The guarantee**: no message is handed to the provider after the answer 200, except in the instant described in "What is left". Under the lock of the contact, the gate (`ConsentGatedNotificationSender`) checks the entries, which cannot change meanwhile, then the inbox, and **the inbox once more as the last thing before the call**. An opt-out without a later `START` refuses the message, with the code that the clinic will see once it is applied: `OPTED_OUT`, or `SMS_UNAVAILABLE` if it must not know.
- **Applying** (`OptOutInboxJob`, every second, on the scheduler of the application, so with `ScheduledTaskErrorConfig` and `FatalErrorShutdown`):
  - Each row is claimed by a conditional `UPDATE`, for 30 seconds: several instances can run, and another one takes over after a crash.
  - In one transaction of 3 seconds at most: the lock of the contact, asked for without waiting, then the entries by increasing id, as before; the entries, the audit and `processed_at` are committed together. If a message holds the lock, the row is released, and tried again at the next run.
  - **Without any limit of attempts.** An unexpected failure is an ERROR `OPT_OUT_NOT_APPLIED` and the grouped alert, and waits for the end of the lease. The other contacts go on, and the messages to this one stay blocked.
  - **Order per contact**: `(received_at, id)`. `received_at` is read once, before the first attempt of the `INSERT`. Under the lock, a request is only applied if no earlier one of the same contact is left: a `START` cannot overtake a `STOP` that another instance has claimed. The gate uses the same order.
  - `app.opt-out-inbox.enabled` is a setting of its own: stopping the retries of the messages must not stop the opt-outs.
- **`21610` goes through the inbox too.** Options: apply it directly, as before, or record it like the others. Applied directly, it needed the lock again, for which it had to wait behind the other messages to this contact: the same starvation. In the inbox, it blocks the next message at once, in the same order as the `STOP` and `START`, and with the same attempts. It is still recorded after the release of the lock: its `INSERT` needs a connection of the pool, for which a sending must never wait under the lock.
- **Law 25**: the row holds a phone number or an email, and it must, to be compared with the contacts. Therefore:
  - it is **deleted as soon as it is applied**, normally about a second after the request. What lasts is the date on the entries, as before;
  - if the application stops between the commit and the deletion, an hourly task deletes the processed rows after **24 hours** (`OPT_OUT_INBOX_RETENTION`), with a WARN. The row has no effect meanwhile;
  - a row that is not applied is never deleted: it would lose the withdrawal of a consent;
  - a number that is on no list is recorded too, since finding out would need more than the `INSERT`, and is deleted by the same path;
  - `contact_key` is never logged: only the id, the type and the class of an exception are, and `InboundOptOut#toString` leaves it out. Not hashed: a hash of a phone number can be reversed by trying them all, so it would protect nothing;
  - `contact_key` is `NULL` in one case: the unsubscription of an entry whose email is not valid, which `entry_id` identifies.
- **No foreign key** on `clinic_id` and `entry_id`: no cascade on MySQL 9.7.4, and the `INSERT` would wait for a lock on the entry. A request whose clinic or entry was deleted changes nothing, and is deleted.
- **Deadline**: it only covers the `INSERT`, and the search of the token for the unsubscribe link. `OptOutDeadline` goes from 12 to 11 seconds: the previous worst case, 12 + 1 = 13, forgot that Hikari can spend its `validation-timeout` on a dead connection on top of the wait. That timeout goes from 5 seconds (default) to 1. **Worst case: 11 + 1 (validation) + 1 (statement) = 13 seconds**, below 15.
- **Every overload is a 503 for an opt-out**: also the timeout that Hibernate reports as a `JpaSystemException`, which was a 500, and the fifth conflict in a row, which was a 409. Same ERROR `STOP_NOT_RECORDED` or `UNSUBSCRIBE_NOT_RECORDED`, and same alert.
- **`SERVICE_BUSY` only for an exhausted pool**: `HikariPool` throws the same exception when it could not open any connection, with that failure as its cause. A refused connection is now a 500, as any other failure of the database.
- **What is left**:
  - An opt-out committed between the last look at the inbox and the handover to the provider, in the same instant, crosses the message, as a reply sent during the call does. Before, the opt-out would have waited, and the message would have left before its answer: the patient gets the same SMS. The answer 200 can now come during a call that had already begun.
  - For about a second, `/dashboard` does not show the opt-out yet, and a `START` has no effect on the entries: a message in that second is `CANCELLED`, and not sent again.
  - `received_at` comes from the clock of the instance. During a deployment, two instances whose clocks differ could invert a `STOP` and a `START` received within that difference.
  - A `START` whose `INSERT` was tried again for seconds, while a later `STOP` was received, applied and deleted, would cancel it. **Fixed**: see "A late `START` never cancels a later `STOP`".
  - A network that stops answering in the middle of a statement is not covered (no `socketTimeout` is set).
- **Measured** by `StopDuringSendingsTest`, two messages in a loop that hold the lock for 350 ms each: 200 in 22 ms for a `STOP` and 85 ms for an unsubscription on H2, 30 ms and 94 ms on MySQL 9.7.4, and **0 messages after the answer** (before: 503 after 9 seconds, and 5 messages).
- Proof: `StopDuringSendingsTest`, `OptOutInboxTest`, `OptOutInboxSchedulingTest`, `OptOutWaitTest`, `OptOutDeadlineTest`, `OptOutRetryTest`, `StopUnderSaturationTest`, `OptOutRaceTest`, `ContactLockTest`, `HikariPoolTimeoutTest`, `ConnectionErrorApiTest`, `ApplicationSettingsTest`, `NoPatientPiiInLogsGuardTest`, `SchemaMigrationTest#v9AddsTheInboxOfTheOptOuts`. Whole suite: 1959 tests, 0 failures, 0 skipped, on H2 and MySQL 9.7.4 (not run locally on MySQL 8). Bugs planted on purpose, all caught: inbox not read by the gate, `START` and `STOP` in the wrong order, processed rows not deleted.

## 2027-01-01 — A patient request ends within 13 seconds, and an overload is a 503

- Question: QA accepted the send retries with six minors. Four share a cause: what happens when the pool is exhausted or a contact stays busy. How long may an opt-out wait, what may it hold meanwhile, and what does the caller learn?
- **A single deadline for an opt-out** (`OptOutDeadline`), passed to all its steps: the connections, the statements, and every new attempt. Since "An opt-out is received at once, and applied afterwards", receiving an opt-out takes no lock, and these steps are only the `INSERT` and the search of the token. The previous limits applied to each step, and added up: a `STOP` could wait for 11 seconds of connections, then for each call ahead, then start again.
  - 11 seconds, and no attempt starts less than 3 seconds before the end, since a wait for a connection cannot be shortened for one request. The statements of an attempt have a timeout (that of its transaction, in whole seconds, 1 at least), and the pool can spend 1 more second on a dead connection (`validation-timeout`). **Worst case: 11 + 1 + 1 = 13 seconds**, below the 15 of Twilio and of the frontend. For the unsubscribe link, the search of the token is included.
  - The first version also waited for the calls to the same contact within this deadline, and lost the opt-out if they lasted: the inbox replaced it.
  - Not covered: a network that stops answering in the middle of a statement (no `socketTimeout` is set).
- **An opt-out holds no connection while it waits for a contact**, now when the task applies it. Options: A / keep waiting in the database, with a short `innodb_lock_wait_timeout` for the session, to be restored before the connection goes back to the pool, and another setting for H2. B / ask for the lock without waiting (`FOR UPDATE SKIP LOCKED`), and if it is taken, end the transaction and try again later (at the next run of the task, one second later).
  - Choice: B. With A, 17 `STOP` replies still take the pool, only for less time, and a setting that is not restored would follow the connection. B is the same SQL on MySQL and H2.
  - The entries are asked for in the same way, every 25 ms, but within the transaction: the order of the locks is unchanged, and the claims only hold them for a moment.
  - A sending still waits in the database, with its connection: 8 at most, for which the pool is sized.
- **The unsubscribe link** is recorded with the same attempts as a `STOP`, search of the token included. If it fails: ERROR `UNSUBSCRIBE_NOT_RECORDED` with the type of the exception only, and the grouped alert. `GET`, which records nothing, is not tried again.
- **What became of a message is written again for 10 seconds** if no connection is free, and never in the last 5 seconds of the lease; the update still checks `claimed_until`. An SMS that did not leave is therefore retried, instead of ending as `SEND_INTERRUPTED_AMBIGUOUS`. Only if the transaction could not begin: after another failure, the row may have been written.
  - What is left: a pool exhausted for longer than that, or a restart meanwhile. ERROR `NOTIFICATION_RESULT_NOT_RECORDED` with the known result, then the false `SEND_INTERRUPTED_AMBIGUOUS` at the end of the lease.
- **`503 SERVICE_BUSY` with `Retry-After: 2`** when the pool has no connection to give in time, in the controllers and in the security filters (through `/error`), and when an opt-out cannot be recorded because the database is too busy. Not for a connection lost in the middle of a request, nor for a database that refuses the connections, which are a 500. An `Error` is never answered like that.
- Proof: `StopUnderSaturationTest`, `OptOutDeadlineTest`, `OptOutWaitTest`, `NotificationDispatchTest`, `PoolTimeoutTest`, `ConnectionFailuresTest`, `ApplicationSettingsTest`. Whole suite: 1897 tests, 0 failures, 0 skipped, on H2 and MySQL 9.7.4 (not run locally on MySQL 8). Bugs planted on purpose, all caught: token searched once only, alert of the unsubscription removed, result written once only, result written after the lease, lock of the contact waited for in the database, deadline restarted after a wait, last attempt too late to get a connection.

## 2027-01-01 — A claim never waits for a message

- Question: a sending held the locks of the waitlist entries of its contact during the call to the provider, to exclude an opt-out. A claim needs the same entries: with a slow Twilio, it waited for one or several calls, and could exceed the 15 seconds after which the frontend gives up. How to exclude an opt-out without blocking the claims?
- Options: A / shorter timeouts. The claim still waits, and more SMS end without an answer, which is never retried. B / a lock about the contact only, in a table of its own. C / `GET_LOCK` of MySQL: H2 does not have it, so the fast suite would not test it.
- Choice: B, the table `contact_send_locks`, added to `V9`, which is not in production yet. The guarantee about the opt-outs is unchanged (next entry).
- **Lock striping: 4096 rows, and nothing about the patients.** The table has a single column, `stripe`, and the rows 0 to 4095, all created by `V9`. The stripe of a contact is the first 4 bytes of the SHA-256 of `SMS:<E.164 phone>`, or of `EMAIL:<clinic id>:<normalized email>` (the same scope as the opt-outs), modulo 4096. A single function computes it in memory, for the sendings and the opt-outs (`ContactSendLocks#stripeOf`), and it is never stored nor logged. The row is then locked with `SELECT ... FOR UPDATE`.
  - **Why not one row per contact**: the first version stored the SHA-256 itself. There are few enough phone numbers to try them all, so that hash is personal data under Law 25, with a retention period to define and a purge to write. Here, the table is the same with no patient or with a million: nothing to retain, purge or erase. Tests: `SchemaMigrationTest#v9AddsTheContactLocksWithNoOtherColumnThanTheStripe`, `#v9CreatesAllTheStripes`, `ContactLockTest#neitherTheMessagesNorTheOptOutsChangeTheRows`.
  - **A collision only makes one wait for the other.** Two contacts with the same stripe go one after the other, as two messages to the same contact do. The consent, the opt-out and the offer are still those of each contact. Test: `ContactLockTest#aCollisionOnlyMakesTheOtherContactWait`.
  - **Why 4096**: an instance makes 8 calls at once at most (one per thread of the executor). With 8 different contacts, the probability that two of them share a stripe is about 28 / 4096 = 0.7%, and the task that applies a `STOP` finds its stripe held by the message of somebody else in 8 / 4096 = 0.2% of the cases at most, and tries again one second later. Two instances during a deployment double these figures. More rows would gain little; the table is created in less than 0.1 second.
  - The rows always exist, so there is no `INSERT` at runtime, nor the separate transaction that it needed. If a row is missing, nothing is locked: the message does not leave, and a `STOP` is not applied but still blocks the messages, and is reported (`OPT_OUT_NOT_APPLIED`). Never empty this table.
  - `V9` fills it with a cross join of three lists of 16 numbers: MySQL stops a recursive query after 1000 rows by default (`cte_max_recursion_depth`).
  - The query logs of MySQL (`general_log`, `slow_query_log`) would record the stripe with the query, as they would the phone numbers of other queries. Both are off by default: keep them off in production.
  - Several stripes, if a caller ever needs them, are taken once each by increasing number, in one call (`ContactSendLocksTest`). Today, a sending or an opt-out takes one.
  - Changing 4096 or the function later needs a deployment without overlap: two versions that choose different stripes do not exclude each other.
  - Receiving a `STOP` takes no lock: only applying it does.
  - No foreign key, so no cascade on MySQL 9.7.4.
- **Order of the locks** (`ContactSendLocks`), a strict partial order, so no deadlock is possible:
  - a sending: its contact only, that is one stripe;
  - the task that applies a `STOP`, `START`, unsubscription or `21610`: the contact, without waiting, then `waitlist_entries` by increasing id;
  - a claim, a cancellation or the expiration: `slots`, `slot_offers`, `waitlist_entries`, never a contact.
  - The foreign key of `sms_dispatches` still takes a shared lock on one entry, when the dispatch is reserved. The sending holds nothing at that moment, neither before nor after it: it can wait for a claim, and nobody waits for it.
- **The offer is read again under the lock of the contact**, after the consent and right before the dispatch and the call: still pending and not expired, slot open and not started, same clinic. Checked only before, a claim committed while the message waited for its turn did not stop it. The message is then `CANCELLED`, and no dispatch is left.
  - An offer that expired meanwhile is `CANCELLED` as well, but still logged as `NOTIFICATION_DELIVERY_FAILED` and alerted (`OFFER_EXPIRED`): nobody told the patient.
  - **What is left**: a claim committed during the call itself can cross the message. Nothing can take it back, and the late patient is told when opening the link (`409 SLOT_ALREADY_CLAIMED`). Excluding it would make the claims wait again.
- **Connections, for each instance: 18 + 2 = 20 at most.** Both pools were questioned again, and kept:
  - The pool of the application stays at 18. Each of the 8 sending threads keeps a connection during its call, since the lock of the contact belongs to it. With 10, a slow provider would leave 2 to all the requests; with 18, it leaves 10.
  - `DispatchConnections` (2, waiting 5 seconds at most) stays. The dispatch is committed while the lock is held, so from another connection. The claims and the opt-outs no longer hold a connection while they wait for a sending, but a peak of requests can take the whole pool: the message would wait for it, and its contact with it. `OptOutRaceTest#theRequestsThatTakeAllTheConnectionsDoNotBlockAMessage` fails without it.
  - During a rolling deployment, two instances use 40 at most, out of the 151 that MySQL accepts by default.
- **A `STOP` when no connection is free.** It was lost after one wait of 30 seconds (default of HikariCP), whereas Twilio gives up after 15 and does not repeat it.
  - The pool now gives up after 3 seconds (`connection-timeout`), for the whole application. An opt-out tries again with a pause of 250 ms, until the last attempt that can still wait for a connection before the deadline: it fails after about 10 seconds if none is ever free. The unsubscribe link and `21610` follow the same path.
  - No message being sent is waited for: see "An opt-out is received at once, and applied afterwards".
  - If it still fails: 503, an ERROR `STOP_NOT_RECORDED` with the type of the exception only, and the grouped alert. That alert is **off by default** (`OPS_ALERT_EMAIL_ENABLED`): without it, only the log says so.
  - The price is paid by the whole application: see "Without a free connection, the API fails after 3 seconds" below.
- **Without a free connection, the API fails after 3 seconds** (`spring.datasource.hikari.connection-timeout`), instead of 30. It applies to every request and task, not only to the opt-outs.
  - **What the client sees**: `503` with `{"code":"SERVICE_BUSY","message":"Service momentanément occupé, réessayez dans quelques secondes."}` and `Retry-After: 2`, after about 3 seconds. Same answer from `GlobalExceptionHandler` and from `/error`, for the routes with a session, which fail in the security filter. `GET /api/health` needs no connection and still answers 200, so Railway does not restart an overloaded instance.
  - **A claim gets this error too, rather than waiting up to 30 seconds.** It failed before its transaction started: nothing is claimed, the offer is unchanged, and the same link works as soon as a connection is free. The frontend treats any 5xx as an unknown outcome: it reads the offer again. If it is still pending, the patient is told that the attempt could not be confirmed and can try again; if that read fails as well, about 6 seconds after the click, an error screen offers to try again. The patient can lose the slot to a faster one meanwhile, as with any delay.
  - **Why 3 seconds**: the frontend and Twilio give up after 15, so a wait of 30 was useless to both. Worse, a claim could still succeed after its patient had left the page with an error. A `STOP` needs several attempts within these 15 seconds, and 5 seconds would leave it two at most. Transactions normally take milliseconds: when none of the 18 connections is free for 3 seconds, the instance is overloaded, and waiting longer only piles up requests. Shorter, a brief peak would become errors.
  - **The price**: a peak of 3 to 15 seconds, which a longer wait would have absorbed, now gives errors. Nothing in the application retries them except the opt-outs and the outbox; a scheduled task simply runs again next time. The record of what became of a message can fail as well: it is written again for 10 seconds; beyond that, an SMS that left is reported as `SEND_INTERRUPTED_AMBIGUOUS`, a false failure but never a second SMS.
  - It only limits the wait for a connection, not a query nor the wait for a row lock.
  - Test, on a real server: `PoolTimeoutTest`.
- **Timeouts of a call**: the application refuses to start if `connect-timeout` and `read-timeout` together reach 15 seconds (kept since a `STOP` waited for the call; today, the messages to the same contact and the task that applies its opt-outs still do), 50 seconds (`innodb_lock_wait_timeout`) or `claim-lease`. 7 seconds today.
- Proof: `ClaimDuringSlowSendTest` (a claim in less than 1 second while Twilio takes 5), `ContactLockTest`, `ContactSendLocksTest`, `PoolTimeoutTest`, `NotificationDispatchTest#nothingLeavesIfTheOfferEndsWhileWaitingForTheContact`, `StopUnderSaturationTest`, `OptOutRetryTest`, `DispatchConnectionsTest`, `ApplicationSettingsTest`, `NotificationConfigTest#refusesTimeoutsThatAStopCannotWaitFor`, and `OptOutRaceTest`, unchanged in what it proves. Whole suite: 1865 tests, 0 failures, 0 skipped, on H2, MySQL 8.0.44 and MySQL 9.7.4. `V8` to `V9` rehearsed with Flyway and fictitious data on the three of them. Bugs planted on purpose, all caught: offer not read again under the lock, entries locked again by the sending, lock of the contact removed, entries locked before the contact, entries in decreasing order, `read-timeout` at 13 s in `application.yml`, third dispatch connection, dispatch timeout at 30 s, opt-out not tried again, alert removed, startup limit at 50 s only; and for the stripes: another modulo for the opt-outs, the contact not normalized on one side only, a row added at each lock.

## 2026-12-31 — An opt-out and a message to the same contact go one after the other

> Since "An opt-out is received at once, and applied afterwards", this is about **applying** an opt-out to the entries. Receiving it waits for nothing, and the gate reads it in the inbox, under the same lock.

- Question: the gate read the consent, ended its transaction, then recorded the SMS dispatch in another one. A `STOP` committed in between was missed, and the SMS left after it. How to close that window?
- Options:
  - A / read the consent again after the dispatch, without a lock. A `STOP` in progress, written but not committed, is still missed.
  - B / check the consent and record the dispatch in one transaction, under the lock that the `STOP` takes. It is released just before the call to the provider: a `STOP` committed in between is still followed by the SMS.
  - C / keep this lock until the provider has answered.
- Choice: C (`ContactOptOuts#withoutConcurrentOptOut`). B was written first, and refused: no message may leave after an opt-out that is committed.
- **Why no window is left**, as long as the connection that holds the lock is alive: the sending and the opt-out lock the same row of `contact_send_locks`, the stripe of the contact, with `SELECT ... FOR UPDATE`. The sending holds it from before the check until the provider has answered, or the call has failed. Only two orders are possible:
  - the opt-out first: the sending waits for its commit, then reads it (`READ COMMITTED`, after the lock), and nothing is sent;
  - the sending first: the opt-out can only be committed once the call is over. It comes after the message.
  - An entry of the same contact created meanwhile changes nothing: the lock is that of the contact, and the check looks at all the entries of the contact.
- **Emails had the same window**. Same fix, with a lock for the email in the clinic.
- **What this does not cover**:
  - The lock lives as long as its database connection. If it is lost between the check and the call (restart or failover of MySQL, network cut), MySQL releases it without the application knowing. An opt-out could then be committed just before the message leaves. No lock of the database can exclude it.
  - "Leaves" means handed over to the provider. An SMS that Twilio accepted before the `STOP`, or may have received before a timeout, can reach the phone after it. For the keywords that Twilio handles itself, its own block also applies (`21610`).
- **The cost: an opt-out is only applied after the call**, and so after its timeouts at most, `connect-timeout` and `read-timeout` (2 s and 5 s by default; the second one also cuts an answer that never ends). **Claims, cancellations and the expiration no longer wait for it**: the first version locked the entries themselves (see "A claim never waits for a message"). Messages to the same contact go one after the other. The SMS and the email of one offer do not: they are two contacts, each with its own lock, and can leave at the same time (unless the two share a stripe by chance). If several messages follow each other, the opt-out is applied between two of them or after the last one; as it already blocks them from the inbox, they stop at the next one.
- **The dispatch in two steps**: its `INSERT` checks a foreign key, which needs a lock on the entry. Under the lock of the contact, it could wait for a claim, and make a `STOP` wait as well. H2 does not take that lock, and hides it. So:
  - before the lock of the contact, the row is inserted with `sent_at` in the year 9999: a `STOP` ignores it;
  - under that lock, after the check, `sent_at` takes its real value, committed before the call: a restart during the call does not lose it. This `UPDATE` checks no foreign key. Right after the call, still under the lock, the row is deleted if the SMS certainly did not leave.
  - A `STOP` that arrives while an SMS waits for its turn is therefore not attributed to its clinic. A restart before the second step leaves a row that nobody reads, deleted with its entry.
  - The last SMS is now the one with the latest `sent_at`, then the highest id. If two clinics write to the same phone within the same second, in the reverse order of their ids, the `STOP` is attributed to the first one.
- **`21610` is recorded after the release** (`NotificationSender#send` with `afterRelease`): in the inbox, which needs a connection of the pool, for which a sending must not wait under the lock. It is the only opt-out that a sender records.
- **No deadlock between the locks**: the sending only locks its contact, and holds nothing before it. The full order is in "A claim never waits for a message". If the database gives up anyway, nothing is sent and the outbox tries again (`CONSENT_NOT_READ`).
- **No deadlock between the locks and the connections**: the requests, or other messages, can hold the whole pool. The sending must therefore not need a connection of this pool once it has its lock.
  - The consent and the offer are read in the transaction that holds the lock.
  - The dispatch is updated through a small pool of its own (`DispatchConnections`, 2 connections), which only runs short statements that wait for nobody.
- **Connections**: each of the 8 threads of the executor keeps one during its call. The pool goes from 10 (default of HikariCP) to 18, so that a slow provider still leaves 10 to the requests. With `DispatchConnections`, an instance uses 20 at most. MySQL accepts 151 by default.
- **Dispatches**: a new one no longer deletes the older ones. With two SMS for the same entry that overlapped, both failing, the SMS that the patient had received was forgotten, and the `STOP` attributed to nobody. A failure now deletes its own dispatch only, by id. The older ones are deleted once an SMS has left, or may have.
- **Code of the refusal**: an opt-out found through another entry gives `OPTED_OUT` only if the clinic may know it, otherwise `SMS_UNAVAILABLE`.
- **Consent before expiration**: an expired offer of a patient who opted out, or without consent, is `CANCELLED`, without the alert `OFFER_EXPIRED`.
- **Retry job**: a message that waits in the queue of the executor has no claim yet, so each run submitted it again. The job now skips the ids found in that queue, and reads more rows so that they do not hide the next ones. The claims already hide the messages being sent. A set of ids kept aside was tried first: `NotificationRetryTest#aMessageThatNeverLeftIsSentByTheJob` failed, because a lost task left its id there forever.
- Proof: `OptOutRaceTest` (among others `#anOptOutIsNotAppliedBeforeTheEndOfTheCall`, `#theRequestsThatTakeAllTheConnectionsDoNotBlockAMessage`), `DeliveryClassificationTest#anAnswerThatNeverEndsIsCutAtTheTimeout`, `NotificationDispatchTest#anOptOutOfAnotherEntryIsOnlyNamedInItsClinic`, `#anExpiredOfferOfAnUnsubscribedPatientIsCancelled`, `NotificationRetryJobTest`; whole suite: 1800 tests, 0 failures, 0 skipped, on H2 and on MySQL 9.7.4 (not run locally on MySQL 8). Bugs planted on purpose, all caught: locks removed, locks released just before the call, `21610` recorded during the call, dispatches updated through the pool of the application, reserved dispatch counted by a `STOP`.

## 2026-12-31 — Loop 2: send retries and ops alerts

- Question: a message was attempted once, from memory. A failure of a provider, or a restart, lost it, and only a log said so. How to send it again without sending it twice?
- Options: A / retry in memory. B / an outbox in the database, with a scheduled job. C / a message broker.
- Choice: B. A loses everything on a restart. C adds a paid service. The migration `V9` only adds the table `notification_outbox`.
- **Outbox**: one row per offer and channel, written in the transaction that creates the offer, never for a demo. The sending after the commit and the job (every 15 seconds) go through the same atomic claim, an `UPDATE` that only one thread of one instance can win. The claim expires after 60 seconds, so that a message survives a restart. The application refuses to start if this is not longer than the connect and read timeouts together, which must also stay below 15 seconds.
- **No patient data in the table**: the contact, the name and the link are read again for each attempt.
- **Checked again before each attempt**: the offer is pending and not expired, the slot is open and has not started, the clinic is the same, then, once it is the turn of the message, the consent, the opt-outs and the offer again (`ConsentGatedNotificationSender`). Otherwise the message is `CANCELLED`, except when the offer has expired (see "When it fails for good").
- **Never fills the queue of the executor** (1000 places): each run of the job submits at most 200 messages, and at most half of the free places. The rest stays for the new offers.

### Which failures are retried

| Answer | Twilio (SMS), webhook (SMS and email) | Resend (email) |
| --- | --- | --- |
| 2xx | sent | sent |
| Connection never established | retried | retried |
| 408, 5xx | **ambiguous, never retried** (`TWILIO_HTTP_500_AMBIGUOUS`, `WEBHOOK_HTTP_408_AMBIGUOUS`...) | retried with the same key |
| 429 | retried ([20429](https://www.twilio.com/docs/api/errors/20429): not processed, safe to retry) | retried, except `daily_quota_exceeded` and `monthly_quota_exceeded` |
| 409 | final | `concurrent_idempotent_requests` and `resource_locked` retried; `invalid_idempotent_request` final |
| Other 3xx and 4xx | final, such as [21211](https://www.twilio.com/docs/api/errors/21211) (invalid number) and [21610](https://www.twilio.com/docs/api/errors/21610) (STOP, recorded as an opt-out) | final |
| No answer after the request was sent | **ambiguous, never retried** | retried with the same key |

- Sources: [Twilio best practices](https://www.twilio.com/docs/usage/rest-api-best-practices) (exponential backoff; a 429 was not processed), [Resend errors](https://resend.com/docs/api-reference/errors), [Resend rate limit](https://resend.com/docs/api-reference/rate-limit) (`retry-after` in seconds), [Resend idempotency keys](https://resend.com/docs/dashboard/emails/idempotency-keys) (kept 24 hours; the same key and content are not sent again).
- **Twilio after a 5xx or a 408**: the first version retried them, and QA refused it. The page of the [error 20500](https://www.twilio.com/docs/api/errors/20500) says that a `POST` that sends an SMS is not idempotent, and that sending it again after a 500 can deliver several messages. Only what was certainly not processed is retried: no connection, or a 429. The page is about the 500; the other 5xx and the 408, which do not say either whether the SMS left, follow the same rule.
- **Twilio without an answer**: same reasoning (`TWILIO_READ_TIMEOUT_AMBIGUOUS`).
- **An ambiguous message** ends as `FAILED`, and someone is alerted. The price: some of these patients receive nothing by SMS, when the message had not left.
- **The provider decides, not the channel** (`NotificationSender#deduplicatesRetries`, false by default, true for Resend only). It applies to the answers above, to a message interrupted by a restart during the call (`SEND_INTERRUPTED_AMBIGUOUS`) and to an unexpected exception (`UNEXPECTED_ERROR_AMBIGUOUS`). An email sent through `NOTIFICATION_WEBHOOK_URL` is therefore treated like an SMS: the key is sent to the webhook, but nothing proves that it uses it.
- **Resend**: the `Idempotency-Key` is the same for all the attempts of a row, and holds its id and creation time only. All the attempts fit well within the 24 hours.

### When

| Setting (`app.notification.retry.*`) | Value | Why |
| --- | --- | --- |
| `max-attempts` | 5 | four retries, over about 7.5 minutes: 30 s, 1, 2, then 4 minutes |
| `initial-delay`, `max-delay` | 30 s, 5 min | an offer lasts 30 minutes by default: the last attempt must leave the patient time to answer |
| `jitter-factor` | 0.25 | a cancellation notifies everyone at once: the retries must not all come back together |
| `max-retry-after` | 5 min | `Retry-After` can only lengthen the delay, up to this limit |
| `poll-interval` | 15 s | small compared with the first delay |
| `claim-lease` | 60 s | above the timeouts of a call; see below |

No attempt is planned at or after the end of the offer or the start of the slot: the message is then `FAILED`. These values come from reasoning, not from a measurement of real failures.

**What the lease covers.** At startup, the lease is only compared with the connect and read timeouts. Waiting for a database connection or for another message to the same patient, reading the offer and the consent, recording the SMS, or a pause of the JVM can also take time, without a limit that could be added up. A longer lease would delay the recovery after a restart, and would still prove nothing. What prevents a duplicate is not the lease, but the state of the row:

- taken over before the message is handed over: the first worker no longer owns the claim (`claimed_until` changed), and sends nothing;
- taken over after it (`SEND_STARTED`): the second worker gives up (`SEND_INTERRUPTED_AMBIGUOUS`), or sends again only what the provider deduplicates;
- in both cases, the late updates of the first worker change nothing, and are logged as `NOTIFICATION_CLAIM_LOST`.

The price of a lease that ends too early is therefore a failure reported for a message that did leave, never a second message. Tests: `NotificationDispatchTest#aLeaseThatEndsTooEarlyCausesNoDuplicate`, `#aStaleWorkerChangesNothingOnceItsLeaseWasTakenOver`, `#aStaleWorkerCannotStart`.

### When it fails for good

- The row becomes `FAILED`, and an ERROR `NOTIFICATION_DELIVERY_FAILED` gives the ids, the channel, the number of attempts and a code of the application. Never a text of the provider.
- **An offer that expires before its message left** is a failure too (`OFFER_EXPIRED`), whether an attempt was made or not: nobody told the patient. It applies to each channel, even if the other one was sent. If the offer expired while the message waited for another one to the same contact, the row is `CANCELLED` instead of `FAILED`, with the same code, log and alert. It stays `CANCELLED`, without an alert, if the message had become useless: the slot is claimed, has started or is no longer open, the patient left the waitlist, or opted out. If the next attempt would come after the end of the offer, the message fails at once, with the code of its last answer.
- With `OPS_ALERT_EMAIL_ENABLED=true` (off by default), each of the `ADMIN_EMAILS` receives one email per 15 minutes at most, through Resend, with counts by channel and code. They are separate emails: nobody sees the addresses of the others.
- A failed alert is logged (`OPS_ALERT_NOT_SENT`) and never causes another one. Its counts are kept for that administrator, and added to those of the next window. If Resend had accepted it without answering, the same failures are reported twice: better than never.
- 21610 is logged as a failure but not alerted: the patient chose it, and there is nothing to repair.
- `SMS_UNAVAILABLE` (`CANCELLED`, no alert, for the same reason): the patient replied `STOP`, but not to this clinic. It is not `OPTED_OUT`, so that the outbox does not say more than the clinic may see.

### Which clinic a STOP answers

- Question: `sms_dispatches` tells which clinic sent the last SMS before a `STOP`. Written before each attempt, it also counted the SMS that never left: a clinic could be told that a patient opted out, although the patient was answering another one.
- Options: A / record after the provider accepted. B / record before, and undo if the SMS did not leave.
- Choice: B. With A, a `STOP` received before the answer of Twilio, or a restart in between, would be attributed to an earlier clinic, or to none.
- Undone after a failure that is certain: no connection, 429, refusal, no provider. The earlier SMS of the same patient are kept meanwhile, and count again.
- Kept after an ambiguous answer: the SMS may have been delivered, and is then the most likely origin of the `STOP`.
- A `STOP` received during a call waits for its end (see "An opt-out and a message to the same contact go one after the other"): if the call fails, it is attributed to the clinic of the earlier SMS.
- Limits: a `STOP` that answers an earlier SMS, received during a call that succeeds, is attributed to the clinic of that call. If the database refuses to undo, the error is logged, and the record stays until the next SMS.
- Without any provider (log fallback), no SMS leaves: a `STOP` is attributed to nobody, and every clinic sees `UNAVAILABLE`.
- Tests: `ConsentNotificationGuardTest#aStopIsNotAttributedToAClinicWhoseSmsFailed`, `#aStopIsAttributedToTheClinicWhoseSmsMayHaveBeenDelivered`, `#aFailedSmsLeavesTheEarlierOneOfTheSameClinic`, `#aStopReceivedDuringTheCallIsAttributedToItsClinic`.

### Limits

- **The 15-minute window of the alerts is per instance**, like their counts, which are in memory: with two instances, an administrator can receive two alerts per window, each about a part of the failures. A restart loses the counts, not the logs. If Resend itself is down, the alert only leaves once it is back.
- The provider is the one configured now, not the one of the previous attempt. After a switch between Resend and the webhook for the emails, an email in progress could be received twice: wait until no row is `PENDING`.
- `NOTIFICATION_RETRY_ENABLED=false` also stops the alerts, and the messages that fail stay `PENDING`.
- A message whose offer expires while the application is stopped is only reported as `FAILED` once it has restarted. If the slot started or was claimed meanwhile, it is `CANCELLED`, with a warning only.
- **Follow-up: `notification_outbox` is never purged.** It grows by one row per offer and channel, without any patient data. A purge would delete production data: it needs Arpan's green light, and a retention period.
- The offer, the slot and the clinic are checked right before the call, under the lock of the contact. That lock does not stop a claim: one committed during the call itself can still cross the message. One committed before, including while the message waited for its turn, cancels it.
- The status is visible to the clinic since Loop 3 (GET /api/slots/{slotId}/deliveries), and a delivery failure reported by Twilio raises the grouped NOTIFICATION_DELIVERY_FAILED alert. Nothing alerts yet when the service itself stops.
- "Sent" means accepted by the provider, not received by the patient.
- **MySQL 9.7.4 can orphan rows when a clinic is deleted directly.** Production runs MySQL 9.7.4 (image mysql:9 on Railway). With the first V9, DELETE FROM clinics left a slot_offers row whose slot and waitlist entry were already gone.
  - Cause: since MySQL 9.6, foreign key cascades are handled by the SQL layer unless innodb_native_foreign_keys=ON (default OFF). See the [MySQL 9.7 release notes](https://dev.mysql.com/doc/relnotes/mysql/9.7/en/) and the [Oracle blog of 2026-01-30](https://blogs.oracle.com/mysql/no-more-hidden-changes-how-mysql-9-6-transforms-foreign-key-management). [Bug #121880](https://bugs.mysql.com/bug.php?id=121880) (open, 9.7.4): a multi-level ON DELETE CASCADE leaves children of the second level. Reproduced locally: the bug script leaves B=3, C=6 on 9.7.4 and 0 on 8.0.44.
  - The trigger is the cascading foreign key fk_outbox_offer from notification_outbox.offer_id to slot_offers, even when the outbox is empty. The constraints exist and are ON DELETE CASCADE; every table is InnoDB.
  - Scope: V1-V8 alone, on 9.7.4, leave nothing after DELETE FROM clinics, DELETE FROM services, DELETE FROM slots or DELETE FROM waitlist_entries. The defect starts with V9.
  - Choice: V9 keeps fk_outbox_clinic and drops fk_outbox_offer. DELETE FROM clinics then removes the clinic, its offers and the outbox. A message whose offer is deleted while the clinic remains is no longer removed by the database; the application does not delete offers on their own, and a delivery whose offer is gone is cancelled (OFFER_NOT_FOUND). DemoClinicCleanupService deletes offers, slots and entries before the clinic, and left nothing even with the old foreign key.
  - Proof: SchemaMigrationTest#deletingAClinicLeavesNoOfferBehind, on MySQL 9.7.4: failed before this change (offers left after DELETE FROM clinics, expected 0), passed after.
- Proof: `NotificationRetryTest`, `NotificationDispatchTest`, `WebhookRetryTest`, `NotificationRetryJobTest`, `DeliveryClassificationTest`, `RetryBackoffTest`, `OpsAlertServiceTest`, `NotificationRetrySchedulingTest`, `SchemaMigrationTest`, `NoPatientPiiInLogsGuardTest`; `V8` to `V9` rehearsed with fake data on MySQL 8.0.44 and 9.7.4; whole suite of the first version: 1676 tests, 0 failures, 0 skipped, on H2, MySQL 8.0.44 and 9.7.4. Eight bugs planted on purpose, all caught: lease ignored, clinic not checked, interrupted SMS sent again, Twilio timeout retried, idempotency key removed, recipient logged, alert window removed, slot not checked again. After the fixes asked by QA (ambiguous answers, decision by provider, attribution of the `STOP`, expired offers, queue, alerts): 1752 tests, 0 failures, 0 skipped, on H2 and MySQL 9.7.4 (not run again locally on MySQL 8), and 13 other planted bugs, all caught.

## 2026-12-31 — The halt waits for the graceful shutdown, and for no log

- Question: after an `Error`, when to halt the JVM if the shutdown hangs? The halt came after 30 seconds, which could interrupt a shutdown that was going well. It was also scheduled after the log of the `Error`, so a log that blocked prevented it.
- Measurement, in the code of Spring 6.2.19 and in the real application: the lifecycle phases stop one after the other, each with its own `spring.lifecycle.timeout-per-shutdown-phase` (30 seconds, the default of Spring Boot, not changed here). Four phases are waited for: the requests in progress, the web server, the executors with the scheduler, the logging system. Only then does the notification executor wait, 20 seconds at most.
- Options: A / a fixed timeout above the sum. B / computed from the timeouts.
- Choice: B, in `ShutdownTimeouts`, computed once at startup:
  - **halt timeout = 4 phases × `spring.lifecycle.timeout-per-shutdown-phase` + 20 s (notification executor) + 10 s (margin) = 150 s today.**
  - The executor takes its 20 seconds from the same constant. The margin is for the other beans, the database connections and the shutdown hooks.
- Order: schedule the halt, log the `Error`, then close the context and exit. If the log blocks forever, nothing is closed, and the JVM is halted after the timeout. Closing comes after the log, so that the JVM does not end before the cause is logged.
- Consequences:
  - A shutdown that hangs lasts up to 150 seconds instead of 30 before Railway restarts the application. One that goes well is not slower.
  - If the thread of the halt cannot be created, the JVM is halted at once, and the `Error` is no longer logged: without a timer, that log could block forever.
- Limits:
  - `spring.task.scheduling.shutdown.await-termination-period` is not in the formula, since it is not set. In `application.yml`, it makes `HaltTimeoutTest` fail if the margin does not cover it; in an environment variable of Railway, nothing detects it.
  - With an unreachable database, closing the connections can exceed the margin. The requests and the notifications are over by then.
- Same day: `StripeClient` turned an `Error` wrapped by the HTTP client into a 502. It now throws it again, as `NotificationHttp` does, with the same `WrappedErrors.throwIfError`.
- Proof: `HaltTimeoutTest` (reads the timeouts from the beans of the real application), `FatalErrorShutdownTest#aLogThatBlocksForeverIsHalted`, `StripeErrorShutdownTest`.

## 2026-12-31 — An Error shuts the application down

- Question: once an `Error` is logged, should the application go on? A scheduled task that threw one no longer ran, while the rest went on: nothing expired the offers any more, and nobody was told.
- Options: A / go on without that task. B / shut down, and let Railway restart the application.
- Choice: B, decided by Arpan: reliability comes first. `FatalErrorShutdown` logs the `Error` without its message, closes the context (`SpringApplication.exit`), then ends the JVM with code 1. It covers a sending thread and any other thread (`UncaughtErrorConfig`), the submission of a notification, a scheduled task, and a request (`GlobalExceptionHandler`, which still answers 500). An exception never shuts anything down.
- Once only: an `AtomicBoolean`. The other `Error`s are logged, and start nothing.
- No deadlock:
  - Closing the context waits for the running requests, tasks and notifications, possibly for the thread that failed. That one only starts a dedicated thread, which closes and exits. It is not a daemon, so that the JVM does not end before it.
  - A second thread, a daemon, calls `Runtime.halt(1)` after a timeout: `System.exit` can hang too, on a shutdown hook. It was 30 seconds at first; see the entry above for the current one.
  - If no thread can be created, which is itself an `OutOfMemoryError`, the JVM is halted at once.
- The tests cannot end their JVM: the exit goes through `ApplicationExit`. Only `BackendApplication.main` registers the real one, and a context without any does not start.
- Consequences:
  - Railway restarts the application, and the scheduled tasks with it. The service is unavailable meanwhile.
  - **Railway only makes 5 restart attempts** (`restartPolicyMaxRetries` in `backend/railway.json`). Beyond that, the service stays stopped until someone restarts it. An alert on the service stopping belongs to Loops 2-3 (no silent failure); it does not exist today.
  - The notifications still queued when the JVM is halted are lost, although their offers exist.
  - A request that always causes an `Error` can stop the service by being repeated.
  - An `Error` at the submission is logged twice: by `FatalErrorShutdown`, then by Spring, since it is thrown again.
- Measurement, in a separate JVM with the real exit and 5 simultaneous `Error`s (H2): code 1, nothing on the standard error stream, no message in the logs. With a shutdown hook that never ends: code 1 as well, after the 30 seconds of that version.
- Proof: `FatalErrorShutdownTest`, `SendingErrorShutdownTest`, `FatalErrorInRequestTest`, `NotificationExecutorTest`, `TestJvmExitGuardTest`; whole suite on H2 and on MySQL 8.4.6: 1197 tests, 0 failures, 0 skipped.

## 2026-12-31 — Consent and opt-outs: same rules for the Errors and the logs

- Question: after the merge of #17 with #18, do the Twilio webhook, the email unsubscribe and `ConsentGatedNotificationSender` follow the rules of the entries below?
- Measurement: an `Error` in each of them already shut the application down, without any patient data in the logs. Two gaps were reproduced by a test that failed:
  - The HTTP client of Spring wraps an `Error` in an exception, which `NotificationHttp` logged and dropped.
  - When a rollback fails as well, `TransactionTemplate` and the interceptor of `@Transactional` log the first exception with its message.
- Choice: `NotificationHttp` throws the `Error` again, and `FrameworkExceptionFilter` covers these two loggers.
- Limit: when the rollback fails after an `Error`, Spring throws the exception of the rollback instead. The `Error` is logged without its message, but the application does not shut down.
- Proof: `NoPatientPiiInLogsGuardTest`, `NativeProvidersTest`, `RollbackFailureLogTest`, `CancelNotificationTest#anErrorOfTheSenderGoesThroughTheConsentGate`.

## 2026-12-31 — An Error is never swallowed

- Question: what to do with an `Error` (`OutOfMemoryError`, `StackOverflowError`...) in the notifications and the scheduled tasks? This replaces a first version of the same day, which caught it, logged it and went on.
- Rule, set by Arpan: never swallow an `Error`. The JVM may be in an inconsistent state, and reliability comes first. An exception is still logged without its message, and the other recipients are still notified.
- Options, to log it only once:
  - A / log it in `OfferNotificationListener`, throw it again, and mark it so that the handler skips it.
  - B / do not catch it: it is logged only where it stops.
- Measurement: with the `Error` thrown again and nothing else changed, two leaks. The JVM prints its message on the standard error stream. When a notification is submitted, Spring stops the `Error` after the commit and logs the whole event: name, email and claim link of the patient.
- Choice: B.
  - In any thread, `UncaughtErrorConfig` logs it: a default handler for the JVM, installed at startup. The notification executor has no thread factory or decorator of its own, so its threads use that handler.
  - After the commit, Spring logs it, and `FrameworkExceptionFilter` (previously for HikariCP only) removes the messages.
  - In a scheduled task, `ScheduledTaskErrorConfig` logs it, then throws it again. The executor keeps it in a `Future`, so no other handler sees it.
- Why B: there is no state to maintain, and the JVM can throw the same `OutOfMemoryError` instance several times, so a mark on it could hide a later one. The channel (SMS, email) is no longer in the log, but the stack trace shows which sender failed.
- Consequences, accepted with the rule:
  - The application shuts down after any of these `Error`s: see the entry above.
  - When the submission fails, the next notifications of the same cancellation are not sent, although their offers exist.
- Limits:
  - An `Error` in a request does not go up to the thread: Spring stops it after the commit, and `GlobalExceptionHandler` answers 500 otherwise. Both log it without its message.
  - The others are listed in `verify-creneaulibre`.
- Proof: `NotificationExecutorTest`, `UncaughtErrorLogTest`, `ScheduledTaskErrorTest`, `CancelNotificationTest#anErrorOfTheExecutorIsLoggedWithoutAnyPatientData`, on H2 and on MySQL 8.4.6.

## 2026-12-31 — Exceptions logged outside our code: HikariCP, slow queries, Errors

- Question: three other paths can write the message of an exception, or SQL with its values. Neutralize them, or only document them?
  - `hibernate.log_slow_query` logs the SQL of the slow queries, values included, at INFO. Disabled by default, but one environment variable enables it.
  - HikariCP logs the full `SQLException` at WARN when a connection breaks during a query.
  - An `Error` (not a `RuntimeException`) thrown in the notification executor: the JVM printed it with its message on the standard error stream. See the entry above.
- Options: A / document the limits. B / neutralize them.
- Measurement: each path was reproduced by a test, which failed before the change: the message, or the query, was logged.
- Choice: B.
  - `SlowQueryLogConfig` forces the property to 0, after all the configured ones.
  - `FrameworkExceptionFilter`, a TurboFilter, logs the same event at the same level, with the types and the frames only.
- Why: each one is a few lines, and none hides a failure: a broken connection stays visible.
- Limits:
  - Hibernate can no longer log the slow queries: use the tools of the database.
  - HikariCP quotes `getMessage()` as text in a few events, when it opens, validates or configures a connection. They are left as they are: no statement of the application is running then.
- Also: `SqlErrorMessageFilter` now denies an exception given as an argument or without any message, and no longer reports as errors the warnings that Hibernate could not read or clear. `StackTraces` also gives the types of the causes of the suppressed exceptions.
- Proof: `HikariExceptionLogTest`, `SlowQueryLogTest`, `SqlErrorLogTest`, `StackTracesTest`, `NoPatientPiiInLogsGuardTest#aSuppressedExceptionLogsNoPatientData`, on H2 and on MySQL 8.4.6. Bugs planted on purpose, one at a time: 13, each caught by one of these tests or by `DemoClinicCleanupServiceTest`.

## 2026-12-31 — SQL errors and scheduled tasks: logged without their message

- Question: how to keep a trace of the SQL errors that Hibernate logs (`SqlExceptionHelper`) and of the failures of the scheduled tasks, without the messages, which quote the refused value?
- Options for the SQL errors: A / logger set to `OFF`. B / a TurboFilter that only denies the message. C / B, which also logs the type of the exception.
- Measurement: a real duplicate whose value holds a name, a phone and an email, on H2 and on MySQL 8.4.6. Without protection, the three are logged on both. A logs no patient data but no error either; B was not run: Hibernate logs the code and the SQLState at WARN only, so nothing would be left with the logger set to ERROR; C logs one ERROR event with the code, the SQLState and the type, at every level from TRACE to ERROR.
- Choice: C (`SqlErrorMessageFilter`). For the tasks, an `ErrorHandler` on the whole scheduler (`ScheduledTaskErrorConfig`) rather than a try in each task.
- Why:
  - An error that nobody sees is a silent failure. Some SQL errors are caught by the application (`AuthService`), and this log is then their only trace.
  - The filter is an allow-list: an unknown message of this logger is denied. It runs before the level checks, so no level bypasses it.
  - A handler on the scheduler also protects the tasks added later.
- Limits: the type comes from a DEBUG event of Hibernate 6.6, so the filter must be registered before `FrameworkLogLevelFloorFilter`, and be checked again when Hibernate is upgraded (`SqlErrorLogTest`). The code appears twice, at WARN by Hibernate and at ERROR by the filter. A level set to `OFF` by an operator still hides the errors. The other loggers that log an exception themselves are not covered (`verify-creneaulibre`).
- Proof: `NoPatientPiiInLogsGuardTest` and `SqlErrorLogTest`, on H2 and on MySQL 8.4.6. Bugs planted on purpose: filter removed, 12 failures; filters in the wrong order, 10; logger set to `OFF` instead, 12; error handler removed, 4; message logged when the demos cannot be listed, 1.

## 2026-12-31 — Production API URL and rollout of migration `V8`
- With the `prod` profile, the application refuses to start unless `APP_API_PUBLIC_BASE_URL` is an `https://` URL. Falling back to the frontend would put a wrong one-click unsubscribe URL in the emails, and HTTP would expose the tokens. Outside production, the fallback and HTTP remain allowed.
- The rollout of `V8` is described below and in `docs/DEPLOYMENT.md`.

Planned merge order: **#16** (judgment skills and CI guards), then **#17** (consent and opt-out, migration `V8`), then **#15** (consent frontend).

This procedure requires Arpan's approval. Nothing in it is executed by the pull request itself.

1. **Rehearsal on a MySQL 8 copy with fictitious data.** Create a disposable MySQL 8.0 database, apply `V1`–`V7`, and add fictitious entries: public self-signups with `consent_given_at`, clinic-added entries without consent, `EMAIL`/`SMS`/`BOTH` channels, and earlier offers. Apply `V8__consent_and_opt_out.sql` with Flyway. Check that every entry has a unique, non-null `unsubscribe_token`; public entries kept their consent (`PATIENT_FORM`, `v1-legacy`); clinic-added entries have no consent until attested; `sms_dispatches` contains the earlier SMS offers of real clinics only.
2. **Backup and notice to clinics.** Take a full MySQL snapshot or backup of production. Tell the clinics that patients they added earlier without recorded consent will not be notified until they attest that consent.
3. **Deployment without overlapping instances.** Confirm that the production `APP_API_PUBLIC_BASE_URL` is an `https://` URL, because the new version refuses to start otherwise. Stop all old backend instances before starting the new one, so that no old instance runs during or after the migration: an old instance would write entries without the new consent data. Then start the new backend, which runs `V8` at startup.
4. **Verification.** Check that `flyway_schema_history` has version `8` with `success = 1`, that `GET /api/health` returns `200`, and that the logs show no startup error. Run `SELECT COUNT(*) FROM waitlist_entries WHERE unsubscribe_token IS NULL;` (expected: `0`) and compare `SELECT COUNT(*), COUNT(DISTINCT unsubscribe_token) FROM waitlist_entries;` (both values must be equal). Check the waitlist statuses with fictitious or internal data, without sending real messages unless approved. Configure the Twilio inbound webhook only after approval.
5. **Rollback.** MySQL DDL cannot be rolled back as a whole; do not drop columns while the service is running. Stop the new backend. If the service was not yet reopened and no new data was written, restore the snapshot from step 2 and deploy the previous backend. If new data was written, first save the current database: restoring the snapshot loses every change since then, including opt-outs, which must be reapplied before any message is sent. Prefer fixing forward in that case.

## 2026-12-31 — Email unsubscribe per clinic, SMS `STOP` for all the clinics
- **SMS**: all the clinics send from the same Twilio number. A `STOP` is addressed to that number and says nothing about a clinic, and Twilio blocks the number itself. It therefore applies to all the clinics, as does the error `21610`.
- **Email**: each email names one clinic, and its link carries the token of an entry of that clinic. `POST /api/public/unsubscribe/{token}` only unsubscribes the patient from that clinic, for its current and future entries. A patient who leaves one clinic keeps the alerts of the others.
- Each entry that changes gets an audit log without personal data nor actor, in its own clinic (for SMS, only the clinic to which the opt-out is attributed; see below): `WAITLIST_SMS_OPTED_OUT`, `WAITLIST_SMS_OPTED_IN`, `WAITLIST_SMS_CARRIER_OPT_OUT_21610` or `WAITLIST_EMAIL_UNSUBSCRIBED`.

## 2026-12-31 — An SMS opt-out is not revealed to another clinic: `UNAVAILABLE`
- The Twilio number is shared, so an incoming reply does not tell which clinic the patient answers. The opt-out is attributed deterministically:
  - **`STOP`** (and the other opt-out keywords, and `OptOutType=STOP`): to the clinic that handed the most recent SMS to that number to a provider before the `STOP`. `ConsentGatedNotificationSender` records each such SMS in `sms_dispatches`, except those that certainly did not leave (see "Which clinic a STOP answers"), ordered by the time they were handed over, then by id. V8 backfills earlier offers of real clinics to patients who chose SMS. Demo clinics never send SMS and are ignored.
  - **`21610`**: to the clinic whose SMS Twilio refused.
  - **No clinic can be determined**: every clinic sees `UNAVAILABLE`. This is the most protective choice for the patient: no clinic is told that the patient opted out, and no SMS is sent.
  - A repeated `STOP` or `21610` while the number is already opted out keeps the original attribution.
  - New entries in the attributed clinic inherit `OPTED_OUT`; new entries elsewhere inherit `UNAVAILABLE`.
- Only the attributed clinic sees `OPTED_OUT` and receives audit events for the opt-out and for the later `START`. Every other clinic sees `UNAVAILABLE`, both for entries created after the opt-out and for entries that already existed, replacing the previous behavior (a misleading `OK` for new entries, and `OPTED_OUT` revealed to every clinic that already had the patient).
- The response gives neither the reason, nor a clinic, nor a date. An SMS attestation for `UNAVAILABLE` returns `409 CHANNEL_UNAVAILABLE` with a neutral message.
- `UNAVAILABLE` entries are left out of SMS offers and of `cancel-preview`, while a consented email can still be used. `ConsentGatedNotificationSender` also checks the phone number in all the clinics right before each message: after a `STOP`, no SMS is sent.
- `START`/`UNSTOP`/`YES` clears the opt-out and restores the statuses in every clinic.
- Remaining limit: the other clinics can see that SMS is unavailable for this number, which may suggest an opt-out, but not where or when it happened. If the entry of the last SMS has been deleted, the attribution of a later `STOP` can fall back to an earlier recorded SMS.

## 2026-12-31 — `OptOutType` and more keywords for Twilio
- With [Advanced Opt-Out](https://www.twilio.com/docs/messaging/tutorials/advanced-opt-out), Twilio adds `OptOutType` (`STOP`, `START` or `HELP`) to the webhook when it recognizes a keyword. It prevails over the text, so that customized keywords work and the application agrees with Twilio. `HELP` changes nothing.
- Without it, the text is compared with our own list, which now includes `REVOKE` and `OPTOUT` (opt-out keywords of Twilio) and `YES` (opt-in).
- Limit: on toll-free numbers, Twilio does not lift its own block for `YES`, only for `START` and `UNSTOP`. The next message then fails with `21610`, which records the opt-out again.

## 2026-12-31 — SMS in GSM-7, texts in sync with the frontend
- The guillemets `« »` around the name of the service were removed from the SMS. They are not in GSM 03.38, and a single such character switches the whole message to UCS-2: 70 characters per segment instead of 160, hence a higher cost. The emails keep them.
- `Gsm7Test` checks the character table and the STOP notices; `NativeProvidersTest` checks the whole message with it. Names typed by a clinic are sent as is: a `ç` or an `ê` in one of them still switches the message to UCS-2.
- `ConsentTexts` now holds all the messages sent to patients and the wording of the public form. `ConsentTextsSyncTest` compares the consent texts with `frontend/src/i18n/dictionaries.ts` and fails if they differ, since the stored version must refer to what the patient really read.

## 2026-12-31 — Unsubscribe requests limited by token
- `POST /api/public/unsubscribe/{token}` allows 20 requests per minute per token instead of per IP address. With the one-click of RFC 8058, mail providers send the requests of many patients from a few shared addresses, and a limit per address would lose legitimate ones.
- The key is the SHA-256 of the token, so that the limiter keeps no secret and no long value in memory.
- Consequence: trying many different tokens is not limited here. They are unguessable.

## 2026-12-31 — One normalization and `400 INVALID_CONTACT`
- `ContactNormalizer` is the only path for the contacts of patients: creation by the clinic, attestation, public form, comparison with the opt-outs, and sending. A contact that it cannot normalize could not be compared with the opt-outs, so it is refused with `400 INVALID_CONTACT`, and never used for sending if it is already stored.
- North American numbers follow the NANP with or without `1` or `+1`: 10 digits, area code and exchange starting with 2 to 9. Before, any `+1` number of a valid E.164 length was accepted. The other countries need `+` and 8 to 15 digits.
- A missing contact remains a `VALIDATION_ERROR`; only a contact that is present but invalid is an `INVALID_CONTACT`.

## 2026-12-31 — Framework logs: a filter, not only levels

- Question: how to keep the DEBUG and TRACE logs of the frameworks, which contain patient data, out of the technical logs?
- Options: A / INFO level on the parent loggers. B / A, plus a Logback TurboFilter that denies these events.
- Measurement: with `org.hibernate.orm.jdbc.bind` set to TRACE, A logs the bound SQL values; B logs nothing.
- Choice: B (`FrameworkLogLevelFloorFilter`), and logs on the console only: the previous configuration also wrote them to `/tmp/spring.log`.
- Why: a level is only a default, which a more specific logger bypasses. The filter runs before the level checks.
- Limits: other packages, events at INFO and above, `spring.jpa.show-sql`, and a configuration replaced with `LOGGING_CONFIG` are not covered (`verify-creneaulibre`).
- Proof: `FrameworkLogLevelFloorTest`; without the filter, 10 of its 14 cases fail, including the one that runs a real query.

## 2026-12-31 — Backfill of the consent per channel (migration `V8`)
- **Entries of the public form** (`consent_given_at` set) keep their consent, for the channels that the patient chose and whose contact is present: `consent_source = PATIENT_FORM`, `consent_text_version = v1-legacy`. These patients agreed to the wording that preceded the versioned texts, so they are not given the current version, `2026-12-31.v1`.
- **Entries added by a clinic** (`consent_given_at` null) have no proof of consent. They become `NO_CONSENT` and are **no longer notified** until the clinic attests the consent (`POST .../waitlist/{entryId}/consent`). Under CASL, the sender must be able to prove the consent.
- **Unsubscribe tokens** of existing rows must be unguessable. On MySQL, `UUID()` is derived from the time, and `REPLACE(UUID(), '-', '')` can give the same value to all the rows of an `UPDATE`. The migration therefore uses `RANDOM_BYTES(32)` on MySQL, in a version comment that H2 ignores; H2 uses `UUID()`, which is random there. New tokens come from `RandomTokens`.
- `consent_given_at` is kept, as the date of the first consent whatever the channel.
- `consent_source`, `consent_text_version` and `consent_recorded_by_user_id` describe the **last** consent recorded, except that an attestation by the clinic never replaces `PATIENT_FORM`, which is a better proof: the source, the text version and the existing dates are kept, and only a channel without consent gets a date. The audit log keeps each attestation and its author.

## 2026-12-31 — One consent gate right before the providers
- `ConsentGatedNotificationSender` is the only user of the providers (Twilio, Resend, webhook, log). It reads the consent again for each message, since the patient may opt out while the message is queued. When it cannot check, it does not send.
- `OfferEligibility` applies the same rules earlier, so that patients who cannot be reached keep their turn. It also excludes SMS for `UNAVAILABLE` entries.
- An opt-out is about a phone number or an email, not an entry: it applies whatever the spelling, including to entries created later, in all the clinics for SMS and in one clinic for emails (see above). Neither a clinic nor the public form can cancel it, since anyone can type the contact of somebody else.
- Consequence: only a `START` reply cancels an SMS opt-out, and **nothing in the application cancels an email one**. For a patient who changes their mind, it takes a manual change in the database.
- The opt-outs are stored on the waitlist entries. Deleting all the entries of a contact, for example with a clinic, also deletes its opt-out. Twilio keeps its own list for SMS.

## 2026-12-31 — SMS opt-out with Twilio
- The inbound webhook answers with an empty TwiML, `<Response></Response>`: Twilio already sends the confirmation, and advises against sending another one. See [Advanced Opt-Out](https://www.twilio.com/docs/messaging/tutorials/advanced-opt-out).
- `ARRET` is not one of the default keywords of Twilio. The application honours it, but the patient only gets a confirmation if the keyword is added to Advanced Opt-Out, in French.
- [Error 21610](https://www.twilio.com/docs/api/errors/21610) (unsubscribed recipient) records the opt-out, in case the webhook was missed. Only the direct response of the API is read. Twilio documents that this error can also be reported asynchronously, on the status of the message; that would need a status callback, which is not implemented. *(Superseded by "Delivery status: lost callbacks, reconciliation, and latency (QA of PR #23)" below: a 21610 reported on the status callback, or found by the reconciliation, is now recorded through `inbound_opt_outs`, like the one from the direct API response.)*
- The webhook is authenticated by its [signature](https://www.twilio.com/docs/usage/webhooks/webhooks-security), compared in constant time. Without `TWILIO_AUTH_TOKEN`, everything is refused.

## 2026-12-31 — Unsubscribing from emails
- Each email contains a link to a page of the frontend, and the `List-Unsubscribe` and `List-Unsubscribe-Post` headers of [RFC 8058](https://www.rfc-editor.org/rfc/rfc8058), which let mail software unsubscribe in one click by calling the API directly.
- `GET /api/public/unsubscribe/{token}` is read-only, because mail software and antivirus programs open links by themselves. Only the `POST` unsubscribes. It is idempotent and ignores its body.

## 2026-12-31 — Versioned texts
- `ConsentTexts` holds the texts about consent, in French and in English, with a version stored with each consent. The frontend displays its own copy, which `ConsentTextsSyncTest` compares with them: any change to these texts must be made on both sides, and must also change `ConsentTexts.CURRENT_VERSION`.

## 2026-12-31 — Software factory guardrails: judgment skills and CI guards

- Question: how can bots ship code, tests and PRs autonomously without breaking the rules that protect patients and clinics?
- Options: A / written rules only. B / written rules, each pointing to the test or CI job that enforces it, with the missing ones marked as known gaps. A was not tried.
- Measurement: bugs planted on purpose, each caught by the new guards:
  - clinic check removed from `SecurityConfig`: 15 of the 22 discovered routes fail; the other 7 have their own owner rule, left in place;
  - clinic check removed from three `SlotService` methods, plus a new unscoped route that the test had never seen: 4 failures, one for each;
  - cancellation limited to 3 patients, claimed slot offered again, phone number logged: 3 failures, one for each.
- Choice: B, with four skills (`design-principles`, `project-goals`, `empirical-research`, `verify-creneaulibre`), this log, and automated guards.
- Why:
  - The skills give every agent the same priorities, limits and list of actions that need Arpan's green light.
  - A written rule can be forgotten; a failing CI job is visible on the PR.
  - A rule that is not enforced must say so, otherwise it gives false confidence.
- Enforced today, in CI jobs `backend` (H2) and `backend-mysql` (MySQL 8):
  - 0 double bookings: `SlotClaimServiceTest` (`onlyOneOfManyConcurrentPatientsWins`, `theSameTokenClickedConcurrentlyWinsOnce`, `claimsOnTwoSlotsSharingTheirPatientsDoNotDeadlock`), `SlotOptimisticLockTest#rejectsAnUpdateBasedOnAStaleVersion`, `SlotCancelConcurrencyTest`, `WaitlistCancelConcurrencyTest`.
  - 0 cross-clinic leaks: `CrossClinicIsolationGuardTest` (new), on every route discovered under `/api/clinics/{clinicId}`.
  - 0 patient data in technical logs: `NoPatientPiiInLogsGuardTest` (new). It found a real leak: `LogNotificationSender` logged the recipient and the claim link, in dev and test but also in production with `NOTIFICATION_ALLOW_LOG_FALLBACK=true`. It now logs the channel only.
  - Offer fairness: `Rule4OfferFairnessGuardTest` (new), `OfferWaveTest#aConcurrentClaimPreventsAnyWave`, `PublicOfferApiTest#theFirstClaimWinsAndTheOthersAreTold`.
  - 0 messages without consent or after an opt-out: a known gap when this entry was written, enforced since Loop 1 (PR #17) by `ConsentNotificationGuardTest`, `TwilioWebhookApiTest`, `PublicUnsubscribeApiTest`, `ContactNormalizerTest` and `ConsentTextsSyncTest`.
- Enforced today, in CI job `guards` (new): no disabled, skipped or focused test, and no build that skips the tests, by `scripts/check-no-disabled-tests.sh`. One documented exception: `backend/Dockerfile`.
- Known gaps, not enforced:
  - Loops 2–3: delivery status visible to the clinic, retries, failure alerts. Retries and alerts on failed messages exist since Loop 2 (see above).
  - SMS delivered in < 30 seconds: latency not instrumented yet.
  - A message already queued when the slot is claimed can still leave: the slot is not checked again before sending. Fixed by Loop 2, which checks it before each attempt.
  - `main` has no branch protection: GitHub does not block a merge when a CI job is red.
- Side effect: the new tests add Spring contexts, whose idle connection pools exceeded the 151 connections of MySQL. The test profile now releases idle connections (peak of 28 instead of 152); the maximum per pool is unchanged.
- Proof: `./scripts/check-no-disabled-tests.sh`; `cd backend && mvn -B test`: 1117 tests, 0 failures, 0 skipped, on H2 and on MySQL 8.4.6; `cd frontend && npm test`: 386 tests passed.

## Maximum notification delivery duration (with retries)

Computed from the actual defaults in `application.yml` (`app.notification.retry.*` and `app.notifications.*`), unchanged:
- `max-attempts = 5` (1 initial attempt + 4 retries)
- `initial-delay = 30s`, doubling per retry (`30s, 60s, 120s, 240s`), capped at `max-delay = 5m` (300s)
- `jitter-factor = 0.25` (up to `+25%`, rounded up to the next second via `ceilToSecond`): `38s + 75s + 150s + 300s = 563s` (9 min 23 s)
- `max-retry-after = 5m` (300s): if a provider returns `Retry-After >= 300s` on every retryable failure, `4 x 300s = 1200s` (20 min)
- `poll-interval = 15s`: up to `4 x 15s = 60s` wait between `next_attempt_at` and pickup
- `connect-timeout = 2s`, `read-timeout = 5s`: up to `5 x 7s = 35s` across 5 HTTP attempts
- `claim-lease = 60s`: if an instance crashes mid-attempt, takeover waits up to `60s + 15s` per interrupted attempt

Totals (always bounded above by the offer deadline `min(slot.startsAt, offer.expiresAt)`, 30 min by default):
- **Worst case without `Retry-After` and without crash**: `563s + 60s + 35s = 658s` (**10 min 58 s**) — exceeds 10 min (600 s) by 58 s.
- **Worst case with `Retry-After: 5m` on all 4 retries**: `1200s + 60s + 35s = 1295s` (**21 min 35 s**).
- **Hard ceiling**: the offer deadline (30 min by default), after which no retry is scheduled.

**Frontend polling**: the frontend polls the API every 5 s at first, then every 30 s, then every 60 s, for up to 30 min, because the worst case of a send (658 s without `Retry-After`, 1295 s with `Retry-After`) exceeds 10 min, and 30 min corresponds to the offer ceiling. The frontend adapts to these durations; the backend retry configuration remains unchanged.

## Delivery status: lost callbacks, reconciliation, and latency (QA of PR #23)

**Connection overrides on the StatusCallback.** Each SMS is sent with
`StatusCallback = ${APP_API_PUBLIC_BASE_URL}/api/webhooks/twilio/status#rc=3&rp=ct,rt,5xx`, and only if
`APP_API_PUBLIC_BASE_URL` is a public `https://` address (not absent, empty, `http://`, `localhost`, `127.x` or
`[::1]`). Sources, checked on 2027-01-01:

- [Webhook connection overrides](https://www.twilio.com/docs/usage/webhooks/webhooks-connection-overrides): the overrides
  are a URL fragment (`#`, then `key=value` pairs separated by `&`); `rc` is the retry count (0 to 5, default 1) and
  `rp` the retry policy (`4xx`, `5xx`, `ct`, `rt`, `all`; default `ct`, a TCP connect or TLS handshake failure).
  "When you validate signatures from Twilio webhooks, omit the fragment. Twilio doesn't include the fragment in the
  signature computation." And: "You can override connections on all product webhooks except for Twilio Conversations and
  Twilio Frontline. You can specify the overrides in webhook URLs in both the API resource properties and TwiML
  attributes." The `StatusCallback` of a message is such an API resource property.
- [Message resource](https://www.twilio.com/docs/messaging/api/message-resource): "Whenever a Message resource's
  `Status` changes, Twilio sends a `POST` request to the Message resource's `StatusCallback` URL."

So Twilio retries a callback that got a 5xx (such as the 503 of a busy database), a connection failure or a read timeout,
up to 3 times, within the total time `tt` (15 s by default). The fragment never reaches the server, so the signature is
checked on the URL without it. Twilio recommends the Webhooks configuration API instead of the overrides; the overrides
remain supported.

**Reconciliation, the safety net.** Every 60 s, `DeliveryReconciliationJob` takes at most 20 SMS rows that Twilio
accepted, with a SID, without a final delivery status (`DELIVERED`, `UNDELIVERED`, `FAILED`), accepted more than
2 minutes ago, and asks Twilio for each one (`GET /2010-04-01/Accounts/{AccountSid}/Messages/{Sid}.json`), at most once
a minute per row. The status is applied by `TwilioDeliveryRecorder`, the same monotonic path as the callbacks, with the
grouped `NOTIFICATION_DELIVERY_FAILED` alert on UNDELIVERED or FAILED, and the carrier opt-out on 21610. A Twilio error
is retried silently at a later run. After the end of the offer (`slot_offers.expires_at`) plus 15 minutes, a row still
without a final status gets `delivery_unresolved_at`, is no longer checked, and is counted (log
`DELIVERY_STATUS_UNRESOLVED`). A signed callback whose SID matches no row still gets 200, is counted, and is logged once
every 100 times (`DELIVERY_STATUS_UNKNOWN_SID`), without the SID. A busy database still gets 503. Only when Twilio is
configured. Logs contain ids and counts only.

**Latency.** `created_at` of `notification_outbox` is DATETIME(6), written to the microsecond, so the latency is
measured to the millisecond. `under30sPct` = SMS delivered in 30 s or less / all SMS with a final status, the failed
ones included (UNDELIVERED, FAILED, or a sending that failed); `failedPct` = failed SMS / the same total. `count` and
the percentiles remain those of the delivered SMS. The window is on `created_at`.

**V10 is idempotent.** V10 is not on `main`. MySQL commits each DDL statement on its own, so a failure in the middle
leaves the previous statements applied. V10 is a Java migration (`db/migration/V10__delivery_status.java`) whose steps
check `information_schema` (or the JDBC metadata for indexes) and skip what is already done: after a failure,
`flyway repair` followed by a new start finishes it.

## Delivery status: second QA review of PR #23

- **21610 before the terminal status.** A delivery status with error 21610 records the carrier opt-out (`CARRIER_21610` in `inbound_opt_outs`) before the terminal status is written, on the webhook and on the reconciliation. If the opt-out cannot be recorded, the terminal status is not written, `CARRIER_OPT_OUT_NOT_RECORDED` is logged and alerted, and the webhook answers 503 so that Twilio retries it. The opt-out of a status has a budget of 6 seconds, so that the whole callback stays under 10 seconds.
- **21610 is an opt-out, not a delivery failure.** It is recorded without the `NOTIFICATION_DELIVERY_FAILED` alert. The clinic still sees `FAILED`.
- **Own scheduler.** The reconciliation runs on its own scheduler of one thread. The default scheduler is declared explicitly, because a single `TaskScheduler` bean would otherwise become the default. A pass stops after 20 seconds, or at the first timeout or 429.
- **Lease.** Each row is claimed with `delivery_claimed_until` (30 seconds), so that two instances do not ask Twilio about the same SID.
- **Twilio answers.** 401 and 403 raise `TWILIO_401` and stop the pass. 404, 5xx and other answers are logged by outcome, without the SID or a phone number, and tried later. 429 stops the pass.
- **Last GET.** After the end of the offer plus 15 minutes, or 45 minutes after the acceptance when the offer has no end, the reconciliation asks Twilio one last time. If there is still no final status, the row gets `delivery_unresolved_at` and the grouped alert `DELIVERY_STATUS_UNRESOLVED` is raised. `smsLatency.unresolvedCount` counts those rows from the database, over all windows.
- **delivered_at.** When the reconciliation reads `DELIVERED`, `delivered_at` is the `date_updated` of Twilio.
- **StatusCallback address.** Private and literal local addresses, and `localhost.`, get no StatusCallback.
- **Index.** `idx_outbox_sms_created (channel, created_at)` covers the window of the latency stats.

## 2027-01-02 — Filled cancelled slots by hour of cancellation (`fillByCancellation`)

- **Cancellation.** The `SLOT_CANCELLED` entry of `audit_logs`, written in the transaction of the cancellation, gives the time of the cancellation. Each slot counts only once. If several `SLOT_CANCELLED` audits exist for the same slot, only the latest one is used: the latest `created_at`, then the highest audit `id` when the times are equal. It is selected among the cancellation audits of the slot dated before the request (`created_at < now`); future audits are ignored. The lower bound of the window is then applied to the selected audit. The totals, `byHour`, `byLeadTime` and the eligible counts all use these unique slots. A slot is normally cancelled at most once: only a `BOOKED` slot can be cancelled, and a slot never becomes `BOOKED` again. No migration.
- **Filled.** The slot is `CLAIMED` now. A claim always sets the slot to `CLAIMED` and its offer to `CLAIMED`, and nothing moves a slot out of `CLAIMED`, so this means that a waitlist offer of that slot was claimed. A slot still `OPEN`, or `EXPIRED` because its start was reached, is unfilled.
- **Cancelled at or after the start.** Not counted: `starts_at` <= `cancelled_at`. Such a slot has already started and can no longer be filled.
- **Eligible patients.** `fillRateGe2hPct` covers all cancellations made at least 2 hours ahead, including those that created no offer. `eligibleCancelled` counts the cancellations made at least 2 hours ahead whose slot has at least one row in `slot_offers`, whatever the status of the offer. `fillRateGe2hEligiblePct` is the filled slots among these eligible slots divided by `eligibleCancelled`; it is `null` when `eligibleCancelled` is 0. Each bucket of `byLeadTime`, including `LT_2H`, also has `eligibleCancelled`. A slot counts once even when several offers were created for it. The 40% target applies to cancellations at least 2 hours ahead with at least one eligible patient.
- **Scope.** All non-demo clinics together, as `smsLatency`. The response has no clinic name or id. Demo clinics are left out, as in `realClinics` and `internalClinics`. The view per clinic (primary metric: filled slots per clinic per month) will come later in a separate PR. The clinic will then come from the JWT, on a clinic route, and not from an admin parameter `?clinicId=`.
- **Hour.** The hour of the cancellation in the time zone of its clinic, computed in Java with `ZoneId`, so that H2, MySQL 8 and MySQL 9.7.4 give the same result. An unknown or empty time zone falls back to `America/Toronto`. `byHour` always returns the 24 hours, 0 to 23, so that a chart has a stable shape; an hour without cancellation has `fillRatePct: null`.
- **Lead time.** `starts_at` - `cancelled_at`. Bounds belong to the upper bucket: exactly 2 h is `H2_6`, exactly 6 h is `H6_24`, exactly 24 h is `GE_24H`. The 4 buckets are always returned.
- **Rates.** One decimal, as `smsLatency`; `null` when the count is 0, never 0.
- **Window.** Same window as `smsLatency`, rolling, on the time of the cancellation. The start is included and the end is excluded: `now - window <= created_at < now`. An audit dated at or after the request is not counted.

## 2027-01-02 — Admin accounts are exempt from the subscription check

- An internal clinic owned by an administrator would lose the core feature when its 14-day trial ends. A non-demo clinic whose `OWNER` is listed in `ADMIN_EMAILS` (case-insensitive) is therefore exempt from the subscription check of `SlotService.cancel`, the only backend operation that requires a subscription. The rule is shared with the admin routes (`AdminProperties#isAdminAccount`). Only the clinic's `OWNER` counts: a listed `STAFF` member does not exempt a clinic, and a demo clinic is never exempt.
- The exemption depends only on `ADMIN_EMAILS`: it ends when the owner's email is removed from that list, and the clinic is then subject to the normal subscription check. It is computed on each request, with no migration and no change to stored data, Stripe or the trial duration.
- Stripe Checkout is refused for an admin account (`409 ADMIN_ACCOUNT`, no call to Stripe), so that nobody subscribes by mistake. FR: `Ce compte administrateur n'a pas besoin d'abonnement.` EN: `This administrator account doesn't need a subscription.` The billing portal remains available to manage a subscription that already exists.

## 2027-01-02 — Erase contact details of removed waitlist entries (issue #27)

- **Removal.** The only way to remove an entry is the clinic route `POST /api/clinics/{clinicId}/waitlist/{entryId}/cancel`, which moves a `WAITING` or `NOTIFIED` entry to `CANCELLED`. No public route lets a person remove their own entry: the person asks the clinic, which uses that route. An unsubscribe or a STOP is an opt-out, not a removal: the entry stays active until removed.
- **Immediate and atomic.** The erasure happens in the transaction of the cancellation, under the same `FOR UPDATE` lock on the entry. If the transaction rolls back (for example on a concurrent offer), the entry is neither cancelled nor erased.
- **Always erased.** `patient_name` becomes `""` (the column is `NOT NULL`), `patient_email` and `patient_phone` ALWAYS become `NULL` — even when the entry carried an opt-out — and `unsubscribe_token` is replaced by a new random value (the column is `NOT NULL UNIQUE`), so that the old unsubscribe link no longer finds the entry.
- **Kept.** The status, the dates, the service, the consent fields (`consent_given_at`, `sms_consent_at`, `email_consent_at`, `consent_source`, `consent_text_version`, `consent_recorded_by_user_id`) and the opt-out timestamps/flags (`sms_opted_out_at`, `sms_last_opt_out_at`, `sms_last_opt_out_id`, `sms_opt_out_hidden`, `email_unsubscribed_at`). None of these holds a contact detail.
- **Rule 2 via `contact_suppressions` (V11).** The earlier plaintext exception (keeping `patient_phone` or `patient_email` on a removed opted-out entry) is replaced by a dedicated `contact_suppressions` table (Flyway migration `V11__contact_suppressions`). Each row stores `channel` (`SMS` or `EMAIL`), `clinic_id` (`NULL` for global SMS, clinic id for per-clinic email), `contact_hash` (64-char hex HMAC-SHA256 of the normalized contact: E.164 phone or lowercased/trimmed email), `source`, and `created_at` (`DATETIME(6)` UTC). Because MySQL treats `NULL` values as distinct in a `UNIQUE` index, a stored generated column `scope_clinic_id = COALESCE(clinic_id, 0)` enforces `UNIQUE (channel, scope_clinic_id, contact_hash)` on H2, MySQL 8 and MySQL 9.7.4.
- **Independent of waitlist rows.** Every applied opt-out (`STOP`, `CARRIER_21610`, `UNSUBSCRIBE`) records its suppression in `contact_suppressions` inside `ContactOptOuts#tryApply`, even when no waitlist entry matches (for example when a `STOP` arrives after removal, or when an opt-out is still pending in `inbound_opt_outs` while `cancel` runs concurrently). Lock order is preserved (`cancel` never takes `contact_send_locks`).
- **`START` removes the SMS suppression.** When a `START` arrives strictly after the last SMS opt-out (both on any locked entries and on `contact_suppressions.created_at`), it deletes the SMS row from `contact_suppressions` and clears `sms_opted_out_at` on any matching entries. Removed entries already have `patient_phone = NULL`.
- **Key management (`CONTACT_HASH_KEY`).** HMAC-SHA256 uses the `CONTACT_HASH_KEY` environment variable (base64-encoded, at least 32 decoded bytes / 256 bits). The application fails fast at startup if the key is missing, invalid base64, or shorter than 32 decoded bytes. It is never derived from another secret and never rotated automatically, because `contact_suppressions` depends on it. Neither the key, the hash nor the contact is ever logged.
- **Backfill in V11.** `V11__contact_suppressions` is an idempotent Java migration that creates `contact_suppressions` and backfills existing opted-out rows (`sms_opted_out_at` / `email_unsubscribed_at`) using `CONTACT_HASH_KEY`. Applying V11 in production requires Arpan's green light and a database backup.
- **Accepted edge case (QA m-5): START in the same second as a pre-V9 opt-out.** For an opt-out recorded before V9, the backfill (`V11__contact_suppressions`, lines 95–99) writes the suppression's `created_at` rounded to the second. If a `START` arrives within that same second, after the entry is erased, it passes the `isAfter` check and can lift the suppression. This is accepted because production has 0 waitlist entries, so the backfill is empty, and the window is less than one second. No code changes.
- **Retention of contact fingerprints.** An SMS suppression (`clinic_id` NULL, `scope_clinic_id` 0) is kept until a `START`, even when a clinic is deleted. An email suppression is kept until the clinic is deleted: `DemoClinicCleanupService`, the only place in the application that deletes a clinic, deletes the `EMAIL` rows of that clinic in the same transaction. If the deletion of the clinic fails, everything is rolled back. A `START` does not affect email suppressions, which belong to each clinic.
- **Offers & related tables.** A `CANCELLED` entry is never returned by `findWaitingIds` and never accepted by `OfferEligibility`, and cancellation expires its pending offers. `slot_offers` holds an offer token (not a contact), `notification_outbox` holds no patient data, `audit_logs` stores the entry id and service id, and `inbound_opt_outs` is deleted once applied.
- **Response.** The cancel response and the clinic list return the erased values: `patientName` is `""`, `patientEmail` and `patientPhone` are `null`, and `smsStatus` / `emailStatus` are `NOT_PROVIDED`.
