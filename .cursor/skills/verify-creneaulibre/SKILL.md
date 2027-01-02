---
name: verify-creneaulibre
description: Exact commands, CI jobs and evidence that prove a CréneauLibre PR. Use when verifying a change, before opening a PR, and before merging one.
---

# Verify CréneauLibre

CréneauLibre is a Java 21 Spring Boot API (`backend/`) and a Next.js app (`frontend/`). Run everything from the repo root, with synthetic data only. Report what was run and what was not.

## Guards

```bash
./scripts/check-no-disabled-tests.sh
```

Fails on disabled, skipped or focused tests, and on builds that skip the tests. The only escape hatch is `guard-allow: <reason>` on the offending line, with a reason of at least 15 characters and only in the files listed in the script (today `backend/Dockerfile`). Anywhere else, the marker itself fails the guard. Disabling a test or weakening a protection requires Arpan's green light (`design-principles`).

## Backend

H2 in memory, nothing to install:

```bash
(cd backend && mvn -B test)
```

One class: add `-Dtest=CrossClinicIsolationGuardTest`.

MySQL 8, required for anything that touches locks, transactions, queries or migrations. Use a **dedicated, disposable** database: the tests delete its data.

```bash
(cd backend && \
  TEST_DB_URL='jdbc:mysql://127.0.0.1:3306/creneaulibre_test?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true' \
  TEST_DB_USERNAME=creneaulibre TEST_DB_PASSWORD=test_password mvn -B test)
```

Without a local MySQL 8, rely on the CI job `backend-mysql` and say so in the PR.

Pass means 0 failures, 0 errors **and 0 skipped**. After the tests, check the reports of the **whole suite**. The script fails if they are missing or empty, if a test was skipped, or if there are fewer than 2113 tests:

```bash
./scripts/check-no-skipped-tests.sh surefire
```

## Frontend

```bash
(cd frontend && npm ci && npm test && npm run lint && npx next typegen && npx tsc --noEmit && npm run build)
./scripts/check-no-skipped-tests.sh vitest
```

The second command reads `frontend/coverage/vitest.json`, written by `npm test`, and requires at least 1027 tests.

The minimums (defaults of the script, used by CI) catch tests that never reach the reports, for example excluded with `@Tag` and `excludedGroups`. They leave a margin, so a smaller loss goes unnoticed: compare the count with the previous one, and raise the minimums as the suites grow. Locally, `mvn test` keeps the reports of deleted or excluded classes: remove `backend/target/surefire-reports` first for an exact count. Lowering a minimum weakens a protection.

## CI jobs that must be green before merge

Defined in `.github/workflows/ci.yml`:

| Job | Name in GitHub | Proves |
| --- | --- | --- |
| `guards` | Guards (No Disabled Tests) | no test is disabled, skipped or focused; no build skips them |
| `backend` | Backend (Spring Boot — H2) | full backend suite on H2, 0 skipped, at least 2113 tests |
| `backend-mysql` | Backend (Spring Boot — MySQL 8) | same suite, real MySQL 8 locks, 0 skipped, at least 2113 tests |
| `backend-mysql-97` | Backend (Spring Boot — MySQL 9.7.4) | same suite on the version of production, 0 skipped, at least 2113 tests |
| `frontend` | Frontend (Next.js) | tests, 0 skipped or todo, at least 1027 tests, lint, types and build |

GitHub does not enforce this yet: `main` had no branch protection on 2026-12-31. Check the five jobs before merging.

## When a guard test fails

- `CrossClinicIsolationGuardTest`, refusal tests: a route reaches another clinic. Fix the route, not the test.
- `CrossClinicIsolationGuardTest#theSameRequestIsAcceptedFromTheVictimItself`: a new route needs a path variable or a body field that the test does not know. Add a real id to `victim()` or a valid value to `body()`.
- `NoPatientPiiInLogsGuardTest`: a log contains patient data. Remove it from the log. It also covers the scheduled tasks and real SQL errors: if one of those fails, look at `ScheduledTaskErrorConfig` or `SqlErrorMessageFilter`. A SQL error must stay visible (type, code, SQLState): never fix it by turning the logger off.
- `SqlErrorLogTest`: `SqlExceptionHelper` logs the message of the database, or no longer logs the error. After an upgrade of Hibernate, check that it still logs a DEBUG event with the exception, which is where `SqlErrorMessageFilter` reads the type.
- `HikariExceptionLogTest`: `FrameworkExceptionFilter` is not registered in `logback-spring.xml`, or HikariCP logs its exceptions differently. Never fix it by turning the logger off.
- `RollbackFailureLogTest`: `FrameworkExceptionFilter` no longer covers the transactions of Spring (`TransactionTemplate`, `TransactionInterceptor`). After an upgrade of Spring, check the names of those loggers.
- `NotificationExecutorTest`, `ScheduledTaskErrorTest`, `NativeProvidersTest#anErrorOfTheHttpClientIsNotSwallowed`: an `Error` is swallowed. Let it through; never catch `Throwable` to make the test pass.
- `FatalErrorShutdownTest`, `SendingErrorShutdownTest`, `FatalErrorInRequestTest`: an `Error` no longer shuts the application down, does it several times, or hangs; or an exception shuts it down. Look at `FatalErrorShutdown` and at its callers.
- `HaltTimeoutTest`: the JVM could be halted during a graceful shutdown. A phase, an executor or a longer timeout was added: update the formula of `ShutdownTimeouts`, not the test.
- `StripeErrorShutdownTest`: an `Error` in a call to Stripe is answered by a 502 instead of shutting the application down.
- `TestJvmExitGuardTest`: a test could end its own JVM, or the real application would not exit. A context that does not start because `ApplicationExit` is missing needs the fake: `@Import(RecordingExit.Config.class)`, already in `@IntegrationTest`. Never use `SystemExit` in a test.
- `UncaughtErrorLogTest`: the default handler of `UncaughtErrorConfig` is not installed, or an `Error` is logged twice or with its message.
- `CancelNotificationTest#anErrorOfTheExecutorIsLoggedWithoutAnyPatientData`: `FrameworkExceptionFilter` no longer covers the transaction callbacks of Spring. After an upgrade of Spring, check the name of that logger.
- `NotificationRetryTest`: a message could be lost, sent twice, or sent after a claim, an opt-out or the end of the offer. Look at `NotificationOutbox` (claim) and `NotificationDispatcher` (checks).
- `NotificationDispatchTest`: a worker whose lease is over changes a row taken over by another one, a message is sent again although its provider does not deduplicate (`NotificationSender#deduplicatesRetries`), or an offer expires without any message nor alert.
- `WebhookRetryTest`: a message that the webhook may have sent is sent again. The webhook is not idempotent, for SMS and email alike.
- `NotificationRetryJobTest`: the retry job can fill the queue of the notification executor, which the new offers need, or submits again the messages that wait in it.
- `ConsentNotificationGuardTest#aStop...`: a `STOP` is attributed to a clinic whose SMS did not leave, or no longer to the one whose SMS the patient received. Look at `ConsentGatedNotificationSender#settle`.
- `ClaimDuringSlowSendTest`: a claim waits for the call to a provider. A sending must lock `contact_send_locks` only, never `waitlist_entries`, `slots` or `slot_offers`.
- `ContactLockTest`: the order of the locks changed, which makes a deadlock possible. An opt-out takes the contact, then the entries by increasing id; a claim never takes a contact. The order is in `ContactSendLocks`: fix the caller, not the test. Also run it on MySQL. If a stripe differs, the sendings and the opt-outs, or two versions of the application, no longer exclude each other: both must use `ContactSendLocks#stripeOf`, with the normalized contact. If the rows changed, something writes to `contact_send_locks`: nothing may, since anything that comes from a contact is personal data.
- `ContactSendLocksTest`: several stripes are no longer taken once each by increasing number (deadlock possible), or a missing stripe is ignored, or named in the error.
- `NotificationDispatchTest#nothingLeavesIfTheOfferEndsWhileWaitingForTheContact`: the offer is no longer read again under the lock of the contact, or before the consent. Look at `ConsentGatedNotificationSender#send` and `NotificationDispatcher#offerRefusal`.
- `StopUnderSaturationTest`, `OptOutRetryTest`, `OptOutDeadlineTest`: a `STOP` or an unsubscription is lost when the pool is full, answers after Twilio or the frontend has given up, answers something else than `503 SERVICE_BUSY` when the database is too busy, or is not reported. Look at `InboundOptOuts#within`, `OptOutRetries`, `OptOutDeadline`, `TwilioWebhookService` and `PublicUnsubscribeService#unsubscribe`. Receiving an opt-out must stay a single `INSERT`, without any lock.
- `StopDuringSendingsTest`: a `STOP` waits for the messages being sent, or a message leaves after its answer. Look at the two reads of the inbox in `ConsentGatedNotificationSender`, under the lock of the contact. It prints what it measured (`QA probe`).
- `OptOutInboxTest`: an opt-out is applied in the wrong order, twice or never, blocks those of other contacts, or its phone number is kept. Look at `OptOutInboxJob`, `InboundOptOuts` and `ContactOptOuts#tryApply`. The gate and the task must use the same order, `(received_at, id)`.
- `OptOutInboxTest#aStart...`, `#theOrderWithinASecondIsKept`, `#anOptOutKnownInSecondsOnlyNeedsALaterSecond`: a `START` cancels an opt-out received after it, or a legitimate one is ignored. Look at `WaitlistEntry#isSmsOptOutBefore`. When in doubt, the opt-out stays.
- `OptOutInboxTest#theRowsOfAContactThatIsClaimedDoNotHideTheOthers`, `#theContactsThatTakeAllTheTimeOfARunDoNotHideTheOthers`: a blocked contact delays the opt-outs of the others. Look at `InboundOptOuts#findDue` and `OptOutInboxJob#applyDue`.
- `OptOutInboxSchedulingTest`: the task that applies the opt-outs no longer runs, depends on the setting of the retries, or hides an `Error`.
- `OptOutWaitTest`: receiving an opt-out waits for a lock, or applying one keeps a connection while it waits for a contact, waits too long for an entry, or loses the request. Also run it on MySQL: H2 does not take the lock of the foreign keys.
- `NotificationDispatchTest#theResultIsWrittenOnceAConnectionIsFree` and the tests after it: what became of a message is no longer written again when the pool is full (an SMS that did not leave is lost), or is written after the lease, or after a write that may have succeeded. Look at `NotificationDispatcher#written`.
- `ApplicationSettingsTest`: a timeout or a pool of `application.yml` no longer fits with what waits for it. It reads the real file: the other tests use the test profile. Change a value only with its reason, in `docs/decisions.md`.
- `DispatchConnectionsTest`: the number of connections per instance changed, or a sending waits longer for one, and a `STOP` with it. Update `docs/decisions.md` and `docs/DEPLOYMENT.md` if it is intended.
- `OptOutRaceTest`: a message can leave after an opt-out is received or applied (the lock must be held until the provider has answered, and the inbox read right before the call), a sending can wait for itself, for a `STOP` or for a connection, or a failed SMS erases the dispatch of another one. Also run it on MySQL. Look at `ContactOptOuts#withoutConcurrentOptOut` and `#recordSmsDispatch`.
- `DeliveryClassificationTest`: an answer of Twilio, Resend or the webhook is classified differently. Never make an SMS without an answer, or after a 408 or a 5xx, retryable: the patient could receive it twice ([20500](https://www.twilio.com/docs/api/errors/20500)). Change a rule only with the official documentation, in `docs/decisions.md`.
- `RetryBackoffTest`: the delays, the limit of `Retry-After` or the deadline changed.
- `OpsAlertServiceTest`: the alert contains more than counts and codes, is sent too often, shows an administrator to another, loses the counts of an alert that failed, or reports its own failures.
- `NotificationRetrySchedulingTest`: the retries are no longer scheduled, or an `Error` in them no longer shuts the application down.
- `SchemaMigrationTest#v9AddsTheOutboxWithoutAnyPatientData`: a column was added to the outbox. It must never hold patient data.
- `SchemaMigrationTest#v9AddsTheContactLocksWithNoOtherColumnThanTheStripe`, `#v9CreatesAllTheStripes`: `contact_send_locks` has another column than `stripe`, or other rows than 0 to 4095. A test that empties the table breaks all the sendings after it.
- `SchemaMigrationTest#v9AddsTheInboxOfTheOptOuts`: a column, an index or a foreign key of `inbound_opt_outs` changed. A foreign key would make a `STOP` wait for a lock.
- `PoolTimeoutTest`, `HikariPoolTimeoutTest`, `ConnectionErrorApiTest`, `ConnectionFailuresTest`: the answer of the API without a free connection (`503 SERVICE_BUSY`, `Retry-After`) changed, in the controllers or in the security filters, or is given to another failure, such as a refused connection, which must stay a 500. Update `docs/API_CONTRACT.md` and `docs/decisions.md` if it is intended.
- `SlowQueryLogTest`: the slow query log of Hibernate can be enabled again. Look at `SlowQueryLogConfig`.
- `FrameworkLogLevelFloorTest`: `logback-spring.xml` is not loaded, writes elsewhere than to the console, or no longer stops the DEBUG and TRACE events of the frameworks. Fix the configuration or `FrameworkLogLevelFloorFilter`.

## What the log level floor does not cover

At DEBUG and TRACE, frameworks log patient data (bound SQL values, request bodies). Setting a level on `org.hibernate` is not enough: a more specific logger, such as `LOGGING_LEVEL_ORG_HIBERNATE_ORM_JDBC_BIND=TRACE`, bypasses it. `FrameworkLogLevelFloorFilter`, a Logback TurboFilter registered in `logback-spring.xml`, runs before the level checks and denies DEBUG and TRACE for `org.hibernate`, `org.springframework`, `_org.springframework` and `org.apache`, whatever is configured. It does not cover:

- **Other packages**: the JDBC driver, HikariCP or any new library follow the configured level (HikariCP: without the messages of its exceptions, see below). Add a package to the filter if it logs patient data.
- **INFO and above**: a framework warning or error that quotes a value is still logged, except in the cases below.
- **What bypasses Logback or its configuration**: `spring.jpa.show-sql` prints to the console; `LOGGING_CONFIG` can load a file without the filter.

## Errors logged without their message

The message of an exception can quote patient data (`Duplicate entry '...'`). The first three protections are tested by `NoPatientPiiInLogsGuardTest`, the others by the test that they name:

- **Application code**: log `StackTraces.withoutMessages(e)`, never `e` nor `e.getMessage()`. It keeps the types and the frames of the causes and of the suppressed exceptions, at any depth (`StackTracesTest`).
- **Scheduled tasks**: `ScheduledTaskErrorConfig` replaces the error handler of the scheduler of Spring Boot, for all the `@Scheduled` methods, including new ones. After an exception, the task runs again; an `Error` is logged, then thrown again, and the application shuts down (`ScheduledTaskErrorTest`, `FatalErrorShutdownTest`). A `TaskScheduler` bean declared by hand would bypass it.
- **SQL errors of Hibernate**: `SqlErrorMessageFilter`, a TurboFilter on `org.hibernate.engine.jdbc.spi.SqlExceptionHelper`, denies the message of the database and logs `SQL Error: 1062, SQLState: 23000, type: java.sql.SQLIntegrityConstraintViolationException` instead, at ERROR. It holds whatever level is set on that logger, and must stay before `FrameworkLogLevelFloorFilter` in `logback-spring.xml`. Only `OFF` silences the errors: do not use it. An exception given as an argument, or without any message, is denied (`SqlErrorLogTest`).
- **HikariCP**: it logs the full `SQLException` at WARN when a connection breaks during a query. `FrameworkExceptionFilter`, a TurboFilter on `com.zaxxer.hikari`, logs the same event with `StackTraces.withoutMessages` instead (`HikariExceptionLogTest`).
- **Failed rollbacks**: when the rollback fails as well, Spring logs the exception that caused it. `FrameworkExceptionFilter` also covers `TransactionTemplate`, used by the consent gate and the opt-outs, and the interceptor of `@Transactional` (`RollbackFailureLogTest`).
- **Slow queries**: `hibernate.log_slow_query` logs the SQL with its values at INFO. `SlowQueryLogConfig` forces it to 0 (disabled), over any property or environment variable (`SlowQueryLogTest`). To look for slow queries, use the tools of the database.
- **An `Error` is never swallowed**: the JVM may be in an inconsistent state. Catch `Exception`, never `Throwable`, and let an `Error` through. Where it stops, `FatalErrorShutdown` logs it without its message and shuts the application down.
  - **In any thread**, including those of the notification executor: `UncaughtErrorConfig` installs the default handler of the JVM at startup. Without it, the JVM prints the message on the standard error stream, outside Logback (`UncaughtErrorLogTest`, `NotificationExecutorTest`). A thread or an executor with its own handler would bypass it.
  - **When a notification is submitted**, after the commit: Spring stops the `Error` and logs it, in a message that quotes the whole event. `OfferNotificationListener` therefore starts the shutdown, then throws the `Error` again: it is logged twice. `FrameworkExceptionFilter` also covers that logger, `TransactionSynchronizationUtils` (`CancelNotificationTest`).
  - **In a scheduled task**: the `Error` ends in a `Future` that nobody reads, so `ScheduledTaskErrorConfig` handles it (see above).
  - **In a request**: Spring MVC wraps the `Error` of a controller, and `GlobalExceptionHandler` answers 500, then shuts the application down (`FatalErrorInRequestTest`). That includes the Twilio webhook and the unsubscribe link (`NoPatientPiiInLogsGuardTest`).
  - **In a call to a provider**: the HTTP client of Spring wraps the `Error` in an exception, so `NotificationHttp` and `StripeClient` take it out and throw it again, with `WrappedErrors.throwIfError` (`NativeProvidersTest`, `StripeErrorShutdownTest`). Any new code that catches the exceptions of an HTTP client must do the same.

## Shutdown after an Error

`FatalErrorShutdown` closes the context, then ends the JVM with code 1, once, from its own thread. If that hangs, another thread halts the JVM, after a timeout computed by `ShutdownTimeouts` from those of the graceful shutdown (150 seconds today; formula in `docs/decisions.md`). It is scheduled before the `Error` is logged, so that a log that blocks cannot prevent it. Railway then restarts the application, but **makes 5 attempts only** (`restartPolicyMaxRetries` in `backend/railway.json`): beyond that, the service stays stopped until someone restarts it. An alert on the service stopping belongs to Loop 3 (no silent failure) and does not exist today.

The tests use `RecordingExit`, which records the calls. Nothing in the suite runs the real `System.exit` or `Runtime.halt`.

Not covered by the protections against messages, by the shutdown, or by both:

- the other loggers that log an exception themselves, such as Tomcat when a filter throws;
- an `Error` in a transaction whose rollback fails as well: Spring logs it, without its message, but throws the exception of the rollback instead, so the application does not shut down;
- the few events where HikariCP quotes `getMessage()` as text, when it opens, validates or configures a connection (`Failed to validate connection`, `Default transaction isolation level detection failed`...): no statement of the application is running then;
- an `Error` in a task given to `submit()` or to a `CompletableFuture`: it stays in the `Future`, and no handler sees it. Use `execute()`, or read the result;
- an `Error` before the default handler is installed, while the application starts;
- an `Error` thrown while logging another one, for example when the memory is exhausted: that log is lost. The JVM then prints the type of the new `Error` only, without any message;
- an `Error` in a scheduled task with a fixed rate or a cron expression, on virtual threads: logged without its message, but several times. All the tasks use a fixed delay today.

## What the cross-clinic guard does not cover

`CrossClinicIsolationGuardTest` only calls the routes that match `/api/clinics/{clinicId}` or `/api/clinics/{clinicId}/...`, and only swaps the ids of their **path**. A change to any of these needs its own test:

- **Routes outside `/api/clinics/{clinicId}`**: `/api/v1/audit-logs` (which returns the data of a clinic), `/api/auth/**`, `/api/admin/**`, `/api/webhooks/**`, and any new prefix. They are never called as an attacker.
- **`/api/public/**`**: offers, waitlist signup, invitations and calendar feeds have no clinic session; a token or a slug gives access. The guard does not check that they reveal only their own clinic.
- **Query parameters**: none is ever sent, so a filter or a page that accepts the id of another clinic is not exercised.
- **Body fields**: a single body is sent to every route. Its only id is `serviceId`, that of the victim. When the attacker uses it on its own clinic, the test checks that no slot or waitlist entry is linked to it, that the data of the victim is unchanged and that the response does not reveal it. Any other id in a body is not covered until it is added to `body()`; the control does not fail if the field is optional.
- **Content of the responses**: a leak is detected by the marker of the victim (names, account emails) and by its offer and invitation tokens. A response that reveals only ids, counts, dates, the patient's email or the default service is not detected.

## Proof section of every PR description

```markdown
## Proof

- Commands run: (exact commands, H2 and/or MySQL 8)
- Backend: X tests, 0 failures, 0 skipped
- Frontend: X tests passed; lint, types and build OK
- Guards: output of ./scripts/check-no-disabled-tests.sh and ./scripts/check-no-skipped-tests.sh
- Not verified: (what was not run, and why)
- Planted bug: (guard or invariant changes only)
```

**Planted-bug proof**: for any change to a guard or an invariant, break the protection on purpose, show that the test fails, then restore it. Give the line that was broken and the test that failed. Never commit the planted bug.
