# CréneauLibre

**Automated cancelled-appointment recovery for clinics and salons.**

When a patient cancels an appointment at the last minute, CréneauLibre automatically notifies matching waitlisted patients (SMS / email) with a unique claim link. The **first click** atomically books the slot — with zero double-booking, even under high concurrency.

---

## Tech Stack

| Layer | Technologies |
| --- | --- |
| **Backend** | Java 21, Spring Boot 3.5, Spring Security (stateless HS256 JWT in an `HttpOnly` cookie or `Authorization` header + BCrypt), Spring Data JPA, Flyway |
| **Database** | MySQL 8 (Flyway-versioned schema `V1__init_schema.sql` + `V2__phase2_consent_and_billing.sql` + `V3__phase3_staff_and_calendar.sql`), H2 in MySQL mode for fast local tests |
| **Frontend** | Next.js 16 (App Router, `output: "standalone"`), React 19, strict TypeScript, Tailwind CSS 4, bilingual **EN / FR**, mobile-first |
| **Quality & CI** | 705 JUnit 5 / MockMvc tests (concurrency, expiration, `AFTER_COMMIT`, security, cookie sessions, rate limiting, public waitlist, notification providers, Stripe billing, `OWNER`/`STAFF` RBAC, team invitations, ICS calendar feed and import), ESLint + TypeScript + Next.js build, GitHub Actions (H2 + MySQL 8), Docker Compose |

---

## Architecture & SQL Concurrency

The critical core of CréneauLibre is concurrent slot claiming (`POST /api/public/offers/{token}/claim`): if 10 patients click their SMS link at the exact same time, **exactly 1** gets `200 OK` (`CLAIMED`), while the other 9 receive `409 SLOT_ALREADY_CLAIMED` and automatically return to `WAITING` if they have no other active offers.

```mermaid
sequenceDiagram
    participant C as Clinic (/dashboard)
    participant API as Spring Boot API
    participant DB as MySQL 8 (InnoDB)
    participant N as NotificationSender (AFTER_COMMIT)
    participant P1 as Patient #1 (/claim/:token)
    participant P2 as Patient #2 (/claim/:token)

    C->>API: POST /slots/{id}/cancel
    API->>DB: Lock slot (FOR UPDATE) -> OPEN + create slot_offers (SecureRandom 64 hex) + waitlist NOTIFIED
    DB-->>API: COMMIT
    API-->>N: AFTER_COMMIT event (bounded async executor)
    N-->>P1: Link /claim/{token1}
    N-->>P2: Link /claim/{token2}
    par Simultaneous click
        P1->>API: POST /public/offers/{token1}/claim
        P2->>API: POST /public/offers/{token2}/claim
    end
    API->>DB: SELECT ... FOR UPDATE (slots -> slot_offers -> waitlist_entries ordered by id)
    DB-->>P1: 200 CLAIMED (slot=CLAIMED, offer1=CLAIMED, offer2=SUPERSEDED, P2->WAITING)
    DB-->>P2: 409 SLOT_ALREADY_CLAIMED
```

### Key Guarantees
- **Global lock ordering** (`slots` → `slot_offers` → `waitlist_entries` sorted by ascending `id`) across all 4 concurrent flows (`claim`, `cancelSlot`, `cancelWaitlistEntry`, `OfferExpirationService`): prevents deadlock cycles. Messages and opt-outs exclude each other through locks of their own (`contact_send_locks`, a fixed set of 4096 rows that holds no patient data), so a claim never waits for a call to Twilio or Resend. An opt-out does not either: it is recorded at once in `inbound_opt_outs`, which blocks the messages, and a task applies it to the waitlists about a second later.
- **Strict claim refusal priority**: `404 OFFER_NOT_FOUND` → `409 SLOT_ALREADY_CLAIMED` (even if `expires_at` has passed) → `410 OFFER_EXPIRED` → `409 WAITLIST_ENTRY_INELIGIBLE`.
- **`AFTER_COMMIT` notifications**: alerts are dispatched only after the SQL transaction commits, on a bounded async thread pool (provider failures are isolated, no PII, tokens or secrets in notification logs).
- **Send retries**: each message is first written to an outbox, in the transaction that creates the offer. Temporary provider failures are retried with a backoff. A message that may already have left is only sent again through Resend, which deduplicates it: never an SMS, nor anything sent to `NOTIFICATION_WEBHOOK_URL`. Final failures are logged, and optionally emailed to `ADMIN_EMAILS` (`OPS_ALERT_EMAIL_ENABLED`, default `false`).
- **Native notification providers**: SMS is sent through **Twilio** and email through **Resend** when configured; any channel without a native provider falls back to the optional `NOTIFICATION_WEBHOOK_URL` (JSON `POST` per message). In `dev`/`test`, an uncovered channel is not sent: only the channel is logged, without the recipient or the claim link.
- **Fail-fast production guards**: outside `dev`/`test` profiles, startup is rejected if `JWT_SECRET` is missing or shorter than 32 bytes, if a Twilio or Resend configuration is partial, or if the `SMS` and `EMAIL` channels are not both covered: each channel needs its native provider (Twilio for SMS, Resend for email) or the fallback `NOTIFICATION_WEBHOOK_URL` (`https://` required). In other words, production needs either `NOTIFICATION_WEBHOOK_URL` or both Twilio + Resend.
- **Public waitlist self-signup**: patients join a clinic's waitlist themselves from the bilingual `/waitlist/[clinicSlug]` page (explicit CASL / Law 25 consent required, duplicate active entries rejected with `409 WAITLIST_ALREADY_JOINED`); clinics copy or share that public link from the `/dashboard` waitlist panel.
- **Session cookies (Phase 2)**: `POST /api/auth/register` and `POST /api/auth/login` set the `creneaulibre_session` `HttpOnly` cookie (`SameSite=Lax`, `Path=/api`, `Secure` outside `dev`/`test`); the frontend authenticates with this cookie (`credentials: "include"`) and never stores the JWT in browser storage. `GET /api/auth/me` restores the session and `POST /api/auth/logout` clears the cookie. `Authorization: Bearer` remains accepted for API clients.
- **Per-IP rate limiting (Phase 2)**: login and registration (15 req/min), public waitlist signup (10 req/min) and public offer claim (20 req/min), as well as the admin routes (30 req/min, `ADMIN_RATE_LIMIT_PER_MINUTE`), answer `429 TOO_MANY_REQUESTS` with a `Retry-After` header when exceeded (`RATE_LIMIT_ENABLED`, default `true`).
- **Consent & phone normalization (Phase 2)**: public waitlist consent is persisted as `consent_given_at` (CASL / Law 25 audit trail), and phone numbers are validated and normalized to E.164.
- **Stripe billing (Phase 2)**: every clinic gets a 14-day free trial. `/dashboard/billing` shows the subscription status and an ROI summary (slots filled this month, active waitlist entries), and starts Stripe Checkout for the **Solo** ($29 CAD/month) or **Clinic** ($49 CAD/month) plans, or the Stripe Billing Portal to manage an existing subscription. `POST /api/webhooks/stripe` verifies the `Stripe-Signature` HMAC-SHA256 signature, applies events idempotently and ignores stale out-of-order events; a clinic with a running subscription cannot start a second Checkout (`409 SUBSCRIPTION_ALREADY_ACTIVE`). Cancelling a slot requires an active subscription or a running trial (`402 SUBSCRIPTION_REQUIRED` otherwise).
- **Team roles (Phase 3)**: clinic accounts are either `OWNER` (full access) or `STAFF` (day-to-day slots, waitlist, services, and calendar view/import). Billing changes, team management and calendar feed token rotation are `OWNER`-only (`403 FORBIDDEN` for `STAFF`). The dashboard shows the current role and hides owner-only actions from `STAFF`, including on `/dashboard/billing`, which is read-only for them.
- **Team invitations (Phase 3)**: from `/dashboard/team`, the `OWNER` invites a colleague by email and shares the generated `/invite/<token>` link (valid 7 days, revocable). The invitee sets a password on the public `/invite/[token]` page and joins the clinic as `STAFF`. Invitation acceptance is serialized with a `FOR UPDATE` lock, so concurrent acceptances of the same link create exactly one account. The `OWNER` can also remove a `STAFF` member.
- **Immediate JWT revocation (Phase 3)**: every protected request checks that the token's `(userId, clinicId)` still exists in the database and applies the current database role. A removed `STAFF` member therefore gets `401 UNAUTHORIZED` on their next request, even if their JWT has not expired, and tokens issued before v1.5 without a `role` claim keep working.
- **Calendar sync (Phase 3)**: `/dashboard/calendar` shows a subscribable RFC 5545 `.ics` feed URL (`GET /api/public/calendar/<token>.ics`) that Google Calendar, Apple Calendar and Outlook can subscribe to; the `OWNER` can rotate the feed token to invalidate the previous URL. The same page imports an `.ics` file or pasted calendar text (max 256 KB) exported from Google, Apple, Outlook or Square into booked slots, skipping duplicates and past events. Feed links are built from the public API address `APP_API_PUBLIC_BASE_URL` (default `http://localhost:8080`).
- **Multi-clinic isolation**: every protected route enforces ownership against the JWT's `clinicId` (`403 FORBIDDEN` on foreign clinic, `404 NOT_FOUND` on foreign resource).

---

## Repository Structure

```text
creneaulibre/
├── backend/                  # Spring Boot 3.5 API + Flyway + 705 tests + Dockerfile
├── frontend/                 # Next.js 16 App Router EN/FR app + Dockerfile
├── docs/
│   ├── SCHEMA.sql            # Reference MySQL 8 schema (12 tables)
│   └── API_CONTRACT.md       # REST API contract v1.5
├── .github/workflows/ci.yml  # GitHub Actions CI (Backend H2 + MySQL 8, Frontend)
├── docker-compose.yml        # Full stack: MySQL 8 + Backend + Frontend
└── .env.example              # Documented environment variables
```

---

## Quick Start

Local Flyway migration V11: `CONTACT_HASH_KEY` must be set in the shell before starting the backend, including with the `dev` profile, because the migration reads this environment variable directly to backfill existing opt-outs.

### 1. With Docker Compose (recommended)

```bash
cp .env.example .env
docker compose up --build
```

- Frontend: `http://localhost:3000`
- Backend API: `http://localhost:8080/api/health`
- With the `dev` profile (local default), `/claim/{token}` links are available directly from the clinic dashboard (`/dashboard` → **Offers** panel on any cancelled slot). The log fallback logs only the channel, without the recipient or the claim link.
- Billing (`/dashboard/billing`) works without Stripe: it shows the trial status and ROI summary, and online payment stays disabled until Stripe is configured.
- The clinic dashboard (`/dashboard`) also shows the clinic's public waitlist link (`/waitlist/<clinic-slug>`), which can be copied or shared so patients can sign up themselves.
- Team management lives at `/dashboard/team` (owner invites and removes `STAFF` members) and calendar sync at `/dashboard/calendar` (`.ics` subscription feed and `.ics` import).

> **Production**: set a profile outside `dev`/`test` (e.g. `SPRING_PROFILES_ACTIVE=prod`), generate `JWT_SECRET` with `openssl rand -hex 32`, and configure notifications: either an `https://` `NOTIFICATION_WEBHOOK_URL`, or the native providers Twilio for SMS (`TWILIO_ACCOUNT_SID`, `TWILIO_AUTH_TOKEN`, `TWILIO_FROM_NUMBER`) and Resend for email (`RESEND_API_KEY`, `RESEND_FROM_EMAIL`). Both channels must be covered, and a partially filled Twilio or Resend configuration is rejected at startup.
>
> **Calendar feeds**: set `APP_API_PUBLIC_BASE_URL` to the public address of the API (default `http://localhost:8080`) so that the `.ics` subscription links point to the deployed backend.
>
> **Billing (optional)**: set `STRIPE_SECRET_KEY`, `STRIPE_WEBHOOK_SECRET`, `STRIPE_PRICE_ID_SOLO` and `STRIPE_PRICE_ID_CLINIC` (all four are required for Checkout), and point a Stripe webhook endpoint at `/api/webhooks/stripe`. Behind a trusted reverse proxy, set `SERVER_FORWARD_HEADERS_STRATEGY=native` so that rate limiting uses the real client address. If the frontend and the API are served from different sites, the session cookie must be `SameSite=None; Secure`.
>
> **Usage statistics (optional)**: `GET /api/admin/stats` is restricted to the users listed in `ADMIN_EMAILS` (comma-separated) and to requests whose `X-Admin-Token` header matches `ADMIN_STATS_TOKEN` (at least 32 characters, otherwise ignored); without a valid session nor that header it answers `401`, and to everyone else `404`. When neither variable is set, nobody has access. In `ADMIN_EMAILS`, only list accounts that already exist, since emails are not verified at registration; they must be `OWNER`s of non-demo clinics, as `STAFF` members and demo accounts get no access. The backend logs a warning at startup for each entry without such an account. See [the API contract](docs/API_CONTRACT.md).

### 2. Local Development (without Docker)

**Backend (Java 21 + Maven 3.9+):**
```bash
cd backend
mvn -B test
# Run against MySQL 8 (dev profile):
SPRING_PROFILES_ACTIVE=dev mvn spring-boot:run
```

**Run backend tests against a real MySQL 8 instance:**
```bash
cd backend
TEST_DB_URL='jdbc:mysql://127.0.0.1:3306/creneaulibre_test?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true' \
TEST_DB_USERNAME=creneaulibre \
TEST_DB_PASSWORD=test_password \
mvn -B test
```

**Frontend (Node 22+):**
```bash
cd frontend
npm ci
npm run dev
```

---

## Documentation

- [REST API Contract (v1.5)](docs/API_CONTRACT.md)
- [MySQL 8 Schema](docs/SCHEMA.sql)

## Production Deployment

See [docs/DEPLOYMENT.md](docs/DEPLOYMENT.md) for the step-by-step Railway + Cloudflare deployment guide (`creneaulibre.ca`).
