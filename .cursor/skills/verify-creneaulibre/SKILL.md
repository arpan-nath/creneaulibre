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

Pass means 0 failures, 0 errors **and 0 skipped**. After the tests, check the reports (it fails if they are missing or empty):

```bash
./scripts/check-no-skipped-tests.sh surefire
```

## Frontend

```bash
(cd frontend && npm ci && npm test && npm run lint && npx next typegen && npx tsc --noEmit && npm run build)
./scripts/check-no-skipped-tests.sh vitest
```

The second command reads `frontend/coverage/vitest.json`, written by `npm test`.

## CI jobs that must be green before merge

Defined in `.github/workflows/ci.yml`:

| Job | Name in GitHub | Proves |
| --- | --- | --- |
| `guards` | Guards (No Disabled Tests) | no test is disabled, skipped or focused; no build skips them |
| `backend` | Backend (Spring Boot — H2) | full backend suite on H2, 0 skipped |
| `backend-mysql` | Backend (Spring Boot — MySQL 8) | same suite, real MySQL 8 locks, 0 skipped |
| `frontend` | Frontend (Next.js) | tests, 0 skipped or todo, lint, types and build |

GitHub does not enforce this yet: `main` had no branch protection on 2026-12-31. Check the four jobs before merging.

## When a guard test fails

- `CrossClinicIsolationGuardTest`, refusal tests: a route reaches another clinic. Fix the route, not the test.
- `CrossClinicIsolationGuardTest#theSameRequestIsAcceptedFromTheVictimItself`: a new route needs a path variable or a body field that the test does not know. Add a real id to `victim()` or a valid value to `body()`.
- `NoPatientPiiInLogsGuardTest`: a log contains patient data. Remove it from the log.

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
