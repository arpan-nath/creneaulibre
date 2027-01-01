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

## 2026-12-31 — Loop 2: send retries and ops alerts

- Question: a message was attempted once, from memory. A failure of a provider, or a restart, lost it, and only a log said so. How to send it again without sending it twice?
- Options: A / retry in memory. B / an outbox in the database, with a scheduled job. C / a message broker.
- Choice: B. A loses everything on a restart. C adds a paid service. The migration `V9` only adds the table `notification_outbox`.
- **Outbox**: one row per offer and channel, written in the transaction that creates the offer, never for a demo. The sending after the commit and the job (every 15 seconds) go through the same atomic claim, an `UPDATE` that only one thread of one instance can win. The claim expires after 60 seconds, so that a message survives a restart. The application refuses to start if this is not longer than the connect and read timeouts together.
- **No patient data in the table**: the contact, the name and the link are read again for each attempt.
- **Checked again before each attempt**: the offer is pending and not expired, the slot is open and has not started, the clinic is the same, then the consent and the opt-outs (`ConsentGatedNotificationSender`). Otherwise the message is `CANCELLED`.

### Which failures are retried

| Answer | Twilio (SMS) | Resend (email) |
| --- | --- | --- |
| 2xx | sent | sent |
| Connection never established | retried | retried |
| 408, 5xx | retried | retried |
| 429 | retried ([20429](https://www.twilio.com/docs/api/errors/20429): not processed, safe to retry) | retried, except `daily_quota_exceeded` and `monthly_quota_exceeded` |
| 409 | final | `concurrent_idempotent_requests` and `resource_locked` retried; `invalid_idempotent_request` final |
| Other 3xx and 4xx | final, such as [21211](https://www.twilio.com/docs/api/errors/21211) (invalid number) and [21610](https://www.twilio.com/docs/api/errors/21610) (STOP, recorded as an opt-out) | final |
| No answer after the request was sent | **ambiguous, never retried** | retried with the same key |

- Sources: [Twilio best practices](https://www.twilio.com/docs/usage/rest-api-best-practices) (exponential backoff; a 429 was not processed), [Resend errors](https://resend.com/docs/api-reference/errors), [Resend rate limit](https://resend.com/docs/api-reference/rate-limit) (`retry-after` in seconds), [Resend idempotency keys](https://resend.com/docs/dashboard/emails/idempotency-keys) (kept 24 hours; the same key and content are not sent again).
- **Not in those sources, chosen here**: the Twilio page says nothing about the 5xx, the timeouts or an idempotency key for a POST. A 5xx is taken for a message that was not created, which is not guaranteed. The webhook follows the rules of Twilio: the key is sent to it, but nothing proves that it uses it.
- **Twilio without an answer**: the SMS may have left. Patients must not receive it twice, so it ends as `FAILED` with `TWILIO_READ_TIMEOUT_AMBIGUOUS`, and someone is alerted. The same goes for an SMS interrupted by a restart during the call (`SEND_INTERRUPTED_AMBIGUOUS`). The price: some of these patients receive nothing by SMS.
- **Email**: the `Idempotency-Key` is the same for all the attempts of a row, and holds its id and creation time only. All the attempts fit well within the 24 hours.

### When

| Setting (`app.notification.retry.*`) | Value | Why |
| --- | --- | --- |
| `max-attempts` | 5 | four retries, over about 7.5 minutes: 30 s, 1, 2, then 4 minutes |
| `initial-delay`, `max-delay` | 30 s, 5 min | an offer lasts 30 minutes by default: the last attempt must leave the patient time to answer |
| `jitter-factor` | 0.25 | a cancellation notifies everyone at once: the retries must not all come back together |
| `max-retry-after` | 5 min | `Retry-After` can only lengthen the delay, up to this limit |
| `poll-interval` | 15 s | small compared with the first delay |
| `claim-lease` | 60 s | above the timeouts of a call |

No attempt is planned at or after the end of the offer or the start of the slot: the message is then `FAILED`. These values come from reasoning, not from a measurement of real failures.

### When it fails for good

- The row becomes `FAILED`, and an ERROR `NOTIFICATION_DELIVERY_FAILED` gives the ids, the channel, the number of attempts and a code of the application. Never a text of the provider.
- With `OPS_ALERT_EMAIL_ENABLED=true` (off by default), `ADMIN_EMAILS` receive one email per 15 minutes at most, through Resend, with counts by channel and code. A failed alert is logged (`OPS_ALERT_NOT_SENT`) and never causes another one.
- 21610 is logged as a failure but not alerted: the patient chose it, and there is nothing to repair.

### Limits

- The counts of the alerts are in memory, for each instance: a restart loses them, not the logs. If Resend itself is down, the alert does not leave either.
- `NOTIFICATION_RETRY_ENABLED=false` also stops the alerts, and the messages that fail stay `PENDING`.
- A message whose offer expires while the application is stopped is `CANCELLED` with a warning, without an alert.
- The slot is checked right before the call, without a lock: a claim in between can still cross a message.
- The status is not visible to the clinic, and nothing alerts when the service itself stops: Loop 3.
- "Sent" means accepted by the provider, not received by the patient.
- **MySQL 9.7.4 can orphan rows when a clinic is deleted directly.** Production runs MySQL 9.7.4 (image mysql:9 on Railway). With the first V9, DELETE FROM clinics left a slot_offers row whose slot and waitlist entry were already gone.
  - Cause: since MySQL 9.6, foreign key cascades are handled by the SQL layer unless innodb_native_foreign_keys=ON (default OFF). See the [MySQL 9.7 release notes](https://dev.mysql.com/doc/relnotes/mysql/9.7/en/) and the [Oracle blog of 2026-01-30](https://blogs.oracle.com/mysql/no-more-hidden-changes-how-mysql-9-6-transforms-foreign-key-management). [Bug #121880](https://bugs.mysql.com/bug.php?id=121880) (open, 9.7.4): a multi-level ON DELETE CASCADE leaves children of the second level. Reproduced locally: the bug script leaves B=3, C=6 on 9.7.4 and 0 on 8.0.44.
  - The trigger is the cascading foreign key fk_outbox_offer from notification_outbox.offer_id to slot_offers, even when the outbox is empty. The constraints exist and are ON DELETE CASCADE; every table is InnoDB.
  - Scope: V1-V8 alone, on 9.7.4, leave nothing after DELETE FROM clinics, DELETE FROM services, DELETE FROM slots or DELETE FROM waitlist_entries. The defect starts with V9.
  - Choice: V9 keeps fk_outbox_clinic and drops fk_outbox_offer. DELETE FROM clinics then removes the clinic, its offers and the outbox. A message whose offer is deleted while the clinic remains is no longer removed by the database; the application does not delete offers on their own, and a delivery whose offer is gone is cancelled (OFFER_NOT_FOUND). DemoClinicCleanupService deletes offers, slots and entries before the clinic, and left nothing even with the old foreign key.
  - Proof: SchemaMigrationTest#deletingAClinicLeavesNoOfferBehind, on MySQL 9.7.4: failed before this change (offers left after DELETE FROM clinics, expected 0), passed after.
- Proof: `NotificationRetryTest`, `DeliveryClassificationTest`, `RetryBackoffTest`, `OpsAlertServiceTest`, `NotificationRetrySchedulingTest`, `SchemaMigrationTest`, `NoPatientPiiInLogsGuardTest`; `V8` to `V9` rehearsed with fake data on MySQL 8.0.44 and 9.7.4; whole suite: 1676 tests, 0 failures, 0 skipped, on H2, MySQL 8.0.44 and 9.7.4. Eight bugs planted on purpose, all caught: lease ignored, clinic not checked, interrupted SMS sent again, Twilio timeout retried, idempotency key removed, recipient logged, alert window removed, slot not checked again.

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
  - **`STOP`** (and the other opt-out keywords, and `OptOutType=STOP`): to the clinic that handed the most recent SMS to that number to a provider before the `STOP`. `ConsentGatedNotificationSender` records each such SMS in `sms_dispatches`, whose auto-increment id orders them even within the same second. V8 backfills earlier offers of real clinics to patients who chose SMS. Demo clinics never send SMS and are ignored.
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
- [Error 21610](https://www.twilio.com/docs/api/errors/21610) (unsubscribed recipient) records the opt-out, in case the webhook was missed. Only the direct response of the API is read. Twilio documents that this error can also be reported asynchronously, on the status of the message; that would need a status callback, which is not implemented.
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
