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

Fails on disabled, skipped or focused tests, and on builds that skip the tests. The only escape hatch is `guard-allow: <reason>` on the offending line. Disabling a test or weakening a protection requires Arpan's green light (`design-principles`).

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

Pass means 0 failures, 0 errors **and 0 skipped**.

## Frontend

```bash
(cd frontend && npm ci && npm test && npm run lint && npx next typegen && npx tsc --noEmit && npm run build)
```

## CI jobs that must be green before merge

Defined in `.github/workflows/ci.yml`:

| Job | Name in GitHub | Proves |
| --- | --- | --- |
| `guards` | Guards (No Disabled Tests) | no test is disabled, skipped or focused; no build skips them |
| `backend` | Backend (Spring Boot — H2) | full backend suite on H2 |
| `backend-mysql` | Backend (Spring Boot — MySQL 8) | same suite, real MySQL 8 locks |
| `frontend` | Frontend (Next.js) | tests, lint, types and build |

GitHub does not enforce this yet: `main` had no branch protection on 2026-12-31. Check the four jobs before merging.

## When a guard test fails

- `CrossClinicIsolationGuardTest`, refusal tests: a route reaches another clinic. Fix the route, not the test.
- `CrossClinicIsolationGuardTest#theSameRequestIsAcceptedFromTheVictimItself`: a new route needs a path variable or a body field that the test does not know. Add a real id to `victim()` or a valid value to `body()`.
- `NoPatientPiiInLogsGuardTest`: a log contains patient data. Remove it from the log.

## Proof section of every PR description

```markdown
## Proof

- Commands run: (exact commands, H2 and/or MySQL 8)
- Backend: X tests, 0 failures, 0 skipped
- Frontend: X tests passed; lint, types and build OK
- Guards: output of ./scripts/check-no-disabled-tests.sh
- Not verified: (what was not run, and why)
- Planted bug: (guard or invariant changes only)
```

**Planted-bug proof**: for any change to a guard or an invariant, break the protection on purpose, show that the test fails, then restore it. Give the line that was broken and the test that failed. Never commit the planted bug.
