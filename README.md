# CréneauLibre

**Automated cancelled-appointment recovery for clinics and salons.**

When a patient cancels an appointment at the last minute, CréneauLibre automatically notifies matching waitlisted patients (SMS / email) with a unique claim link. The **first click** atomically books the slot — with zero double-booking, even under high concurrency.

---

## Tech Stack

| Layer | Technologies |
| --- | --- |
| **Backend** | Java 21, Spring Boot 3.5, Spring Security (stateless HS256 JWT + BCrypt), Spring Data JPA, Flyway |
| **Database** | MySQL 8 (Flyway-versioned schema `V1__init_schema.sql`), H2 in MySQL mode for fast local tests |
| **Frontend** | Next.js 16 (App Router, `output: "standalone"`), React 19, strict TypeScript, Tailwind CSS 4, bilingual **EN / FR**, mobile-first |
| **Quality & CI** | 417 JUnit 5 / MockMvc tests (concurrency, expiration, `AFTER_COMMIT`, security, public waitlist, notification providers), ESLint + TypeScript + Next.js build, GitHub Actions (H2 + MySQL 8), Docker Compose |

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
- **Global lock ordering** (`slots` → `slot_offers` → `waitlist_entries` sorted by ascending `id`) across all 4 concurrent flows (`claim`, `cancelSlot`, `cancelWaitlistEntry`, `OfferExpirationService`): prevents deadlock cycles.
- **Strict claim refusal priority**: `404 OFFER_NOT_FOUND` → `409 SLOT_ALREADY_CLAIMED` (even if `expires_at` has passed) → `410 OFFER_EXPIRED` → `409 WAITLIST_ENTRY_INELIGIBLE`.
- **`AFTER_COMMIT` notifications**: alerts are dispatched only after the SQL transaction commits, on a bounded async thread pool (provider failures are isolated, no PII, tokens or secrets in notification logs).
- **Native notification providers**: SMS is sent through **Twilio** and email through **Resend** when configured; any channel without a native provider falls back to the optional `NOTIFICATION_WEBHOOK_URL` (JSON `POST` per message). In `dev`/`test`, an uncovered channel is simply logged with its claim link.
- **Fail-fast production guards**: outside `dev`/`test` profiles, startup is rejected if `JWT_SECRET` is missing or shorter than 32 bytes, if a Twilio or Resend configuration is partial, or if the `SMS` and `EMAIL` channels are not both covered: each channel needs its native provider (Twilio for SMS, Resend for email) or the fallback `NOTIFICATION_WEBHOOK_URL` (`https://` required). In other words, production needs either `NOTIFICATION_WEBHOOK_URL` or both Twilio + Resend.
- **Public waitlist self-signup**: patients join a clinic's waitlist themselves from the bilingual `/waitlist/[clinicSlug]` page (explicit CASL / Law 25 consent required, duplicate active entries rejected with `409 WAITLIST_ALREADY_JOINED`); clinics copy or share that public link from the `/dashboard` waitlist panel.
- **Multi-clinic isolation**: every protected route enforces ownership against the JWT's `clinicId` (`403 FORBIDDEN` on foreign clinic, `404 NOT_FOUND` on foreign resource).

---

## Repository Structure

```text
creneaulibre/
├── backend/                  # Spring Boot 3.5 API + Flyway + 417 tests + Dockerfile
├── frontend/                 # Next.js 16 App Router EN/FR app + Dockerfile
├── docs/
│   ├── SCHEMA.sql            # Reference MySQL 8 schema (6 tables)
│   └── API_CONTRACT.md       # REST API contract v1.3
├── .github/workflows/ci.yml  # GitHub Actions CI (Backend H2 + MySQL 8, Frontend)
├── docker-compose.yml        # Full stack: MySQL 8 + Backend + Frontend
└── .env.example              # Documented environment variables
```

---

## Quick Start

### 1. With Docker Compose (recommended)

```bash
cp .env.example .env
docker compose up --build
```

- Frontend: `http://localhost:3000`
- Backend API: `http://localhost:8080/api/health`
- With the `dev` profile (local default), `/claim/{token}` links are available directly from the clinic dashboard (`/dashboard` → **Offers** panel on any cancelled slot) and in backend logs.
- The clinic dashboard (`/dashboard`) also shows the clinic's public waitlist link (`/waitlist/<clinic-slug>`), which can be copied or shared so patients can sign up themselves.

> **Production**: set a profile outside `dev`/`test` (e.g. `SPRING_PROFILES_ACTIVE=prod`), generate `JWT_SECRET` with `openssl rand -hex 32`, and configure notifications: either an `https://` `NOTIFICATION_WEBHOOK_URL`, or the native providers Twilio for SMS (`TWILIO_ACCOUNT_SID`, `TWILIO_AUTH_TOKEN`, `TWILIO_FROM_NUMBER`) and Resend for email (`RESEND_API_KEY`, `RESEND_FROM_EMAIL`). Both channels must be covered, and a partially filled Twilio or Resend configuration is rejected at startup.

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

- [REST API Contract (v1.3)](docs/API_CONTRACT.md)
- [MySQL 8 Schema](docs/SCHEMA.sql)
