# Decision log

One entry per choice settled by empirical research. Keep it short.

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
- Enforced today, in CI job `guards` (new): no disabled, skipped or focused test, and no build that skips the tests, by `scripts/check-no-disabled-tests.sh`. One documented exception: `backend/Dockerfile`.
- Known gaps, not enforced:
  - Loop 1: consent capture when a clinic adds a patient, STOP handling, email unsubscribe.
  - Loops 2–3: delivery status visible to the clinic, retries, failure alerts.
  - SMS delivered in < 30 seconds: latency not instrumented yet.
  - A message already queued when the slot is claimed can still leave: the slot is not checked again before sending. Not assigned to a loop.
  - `main` has no branch protection: GitHub does not block a merge when a CI job is red.
- Side effect: the new tests add Spring contexts, whose idle connection pools exceeded the 151 connections of MySQL. The test profile now releases idle connections (peak of 28 instead of 152); the maximum per pool is unchanged.
- Proof: `./scripts/check-no-disabled-tests.sh`; `cd backend && mvn -B test`: 1117 tests, 0 failures, 0 skipped, on H2 and on MySQL 8.4.6; `cd frontend && npm test`: 386 tests passed.

## 2026-12-31 — Framework logs: a filter, not only levels

- Question: how to keep the DEBUG and TRACE logs of the frameworks, which contain patient data, out of the technical logs?
- Options: A / INFO level on the parent loggers. B / A, plus a Logback TurboFilter that denies these events.
- Measurement: with `org.hibernate.orm.jdbc.bind` set to TRACE, A logs the bound SQL values; B logs nothing.
- Choice: B (`FrameworkLogLevelFloorFilter`), and logs on the console only: the previous configuration also wrote them to `/tmp/spring.log`.
- Why: a level is only a default, which a more specific logger bypasses. The filter runs before the level checks.
- Limits: other packages, events at INFO and above, `spring.jpa.show-sql`, and a configuration replaced with `LOGGING_CONFIG` are not covered (`verify-creneaulibre`).
- Proof: `FrameworkLogLevelFloorTest`; without the filter, 10 of its 14 cases fail, including the one that runs a real query.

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

## 2026-12-31 — Exceptions logged outside our code: HikariCP, slow queries, Errors

- Question: three other paths can write the message of an exception, or SQL with its values. Neutralize them, or only document them?
  - `hibernate.log_slow_query` logs the SQL of the slow queries, values included, at INFO. Disabled by default, but one environment variable enables it.
  - HikariCP logs the full `SQLException` at WARN when a connection breaks during a query.
  - An `Error` (not a `RuntimeException`) thrown in the notification executor: the JVM printed it with its message on the standard error stream. See the next entry.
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
  - The application shuts down after any of these `Error`s: see the next entry.
  - When the submission fails, the next notifications of the same cancellation are not sent, although their offers exist.
- Limits:
  - An `Error` in a request does not go up to the thread: Spring stops it after the commit, and `GlobalExceptionHandler` answers 500 otherwise. Both log it without its message.
  - The others are listed in `verify-creneaulibre`.
- Proof: `NotificationExecutorTest`, `UncaughtErrorLogTest`, `ScheduledTaskErrorTest`, `CancelNotificationTest#anErrorOfTheExecutorIsLoggedWithoutAnyPatientData`, on H2 and on MySQL 8.4.6.

## 2026-12-31 — An Error shuts the application down

- Question: once an `Error` is logged, should the application go on? A scheduled task that threw one no longer ran, while the rest went on: nothing expired the offers any more, and nobody was told.
- Options: A / go on without that task. B / shut down, and let Railway restart the application.
- Choice: B, decided by Arpan: reliability comes first. `FatalErrorShutdown` logs the `Error` without its message, closes the context (`SpringApplication.exit`), then ends the JVM with code 1. It covers a sending thread and any other thread (`UncaughtErrorConfig`), the submission of a notification, a scheduled task, and a request (`GlobalExceptionHandler`, which still answers 500). An exception never shuts anything down.
- Once only: an `AtomicBoolean`. The other `Error`s are logged, and start nothing.
- No deadlock:
  - Closing the context waits for the running requests, tasks and notifications, possibly for the thread that failed. That one only starts a dedicated thread, which closes and exits. It is not a daemon, so that the JVM does not end before it.
  - A second thread, a daemon, calls `Runtime.halt(1)` after 30 seconds: `System.exit` can hang too, on a shutdown hook. 30 seconds is above the 20 that the queued notifications have to leave.
  - If no thread can be created, which is itself an `OutOfMemoryError`, the JVM is halted at once.
- The tests cannot end their JVM: the exit goes through `ApplicationExit`. Only `BackendApplication.main` registers the real one, and a context without any does not start.
- Consequences:
  - Railway restarts the application, and the scheduled tasks with it. The service is unavailable meanwhile.
  - **Railway only makes 5 restart attempts** (`restartPolicyMaxRetries` in `backend/railway.json`). Beyond that, the service stays stopped until someone restarts it. An alert on the service stopping belongs to Loops 2-3 (no silent failure); it does not exist today.
  - The notifications still queued when the JVM is halted are lost, although their offers exist.
  - A request that always causes an `Error` can stop the service by being repeated.
  - An `Error` at the submission is logged twice: by `FatalErrorShutdown`, then by Spring, since it is thrown again.
- Measurement, in a separate JVM with the real exit and 5 simultaneous `Error`s (H2): code 1, nothing on the standard error stream, no message in the logs. With a shutdown hook that never ends: code 1 as well, after the 30 seconds.
- Proof: `FatalErrorShutdownTest`, `SendingErrorShutdownTest`, `FatalErrorInRequestTest`, `NotificationExecutorTest`, `TestJvmExitGuardTest`; whole suite on H2 and on MySQL 8.4.6: 1197 tests, 0 failures, 0 skipped.
