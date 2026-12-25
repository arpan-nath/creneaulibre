# REST API Contract — CréneauLibre (v1.4)

Local base URL: `http://localhost:8080/api`
Public frontend URL (for `claimUrl` and Stripe redirects): `http://localhost:3000` by default (configurable via `APP_PUBLIC_BASE_URL`).
Format: JSON (`Content-Type: application/json`), ISO-8601 UTC timestamps (`2027-01-15T14:30:00Z`).
CORS: allows `http://localhost:3000` by default with `allowCredentials: true` (explicit origins via `CORS_ALLOWED_ORIGINS`, never `*`).

## Standard Error Format
All domain and technical errors return:
`{ "code": "ERROR_CODE", "message": "Human-readable message." }`

Standard codes:
- `400`: `VALIDATION_ERROR`, `BAD_REQUEST`, `INVALID_SIGNATURE`
- `401`: `UNAUTHORIZED`, `INVALID_CREDENTIALS`
- `402`: `SUBSCRIPTION_REQUIRED`
- `403`: `FORBIDDEN`
- `404`: `NOT_FOUND`, `OFFER_NOT_FOUND`
- `409`: `CONFLICT`, `EMAIL_ALREADY_EXISTS`, `CLINIC_SLUG_EXISTS`, `SLOT_ALREADY_CLAIMED`, `WAITLIST_ENTRY_INELIGIBLE`, `WAITLIST_ALREADY_JOINED`, `SLOT_NOT_BOOKED`, `SUBSCRIPTION_ALREADY_ACTIVE`
- `410`: `OFFER_EXPIRED`
- `429`: `TOO_MANY_REQUESTS` (with `Retry-After` header in seconds)
- `502`: `BILLING_PROVIDER_ERROR` (Stripe API call failed upstream)
- `503`: `BILLING_NOT_CONFIGURED`

## 1. Health
- `GET /api/health`
  - `200 OK` -> `{ "status": "ok" }`

## 2. Clinic Authentication (JWT + HttpOnly Cookie — v1.4)
Protected endpoints accept authentication via **either**:
1. `Authorization: Bearer <jwt>` header (priority when present), or
2. `creneaulibre_session` `HttpOnly` cookie (`SameSite=Lax`, `Path=/api`, `Max-Age=86400`, `Secure` outside `dev`/`test` or when `APP_COOKIE_SECURE=true`).

- `POST /api/auth/register` (rate-limited: 15 req/min/IP)
  - Body: `{ "clinicName": "Clinique Rosemont", "email": "admin@rosemont.ca", "password": "..." }`
  - Creates the clinic (with a 14-day `TRIAL`/`TRIALING` subscription), the `OWNER` user, and a default service (`Consultation générale`, 30 min).
  - Sets `Set-Cookie: creneaulibre_session=<jwt>; Path=/api; HttpOnly; SameSite=Lax; Max-Age=86400` (plus `Secure` in prod).
  - `201 Created` -> `{ "token": "<jwt>", "clinicId": 1, "clinicSlug": "clinique-rosemont", "clinicName": "Clinique Rosemont", "email": "admin@rosemont.ca" }`
  - `409 Conflict` -> `{ "code": "EMAIL_ALREADY_EXISTS", "message": "..." }` (or `CLINIC_SLUG_EXISTS`)
- `POST /api/auth/login` (rate-limited: 15 req/min/IP)
  - Body: `{ "email": "admin@rosemont.ca", "password": "..." }`
  - Sets `creneaulibre_session` `HttpOnly` cookie.
  - `200 OK` -> `{ "token": "<jwt>", "clinicId": 1, "clinicSlug": "clinique-rosemont", "clinicName": "Clinique Rosemont", "email": "admin@rosemont.ca" }`
  - `401 Unauthorized` -> `{ "code": "INVALID_CREDENTIALS", "message": "..." }`
- `GET /api/auth/me` (protected)
  - Returns the authenticated clinic session and current subscription summary:
  - `200 OK` -> `{ "clinicId": 1, "clinicSlug": "clinique-rosemont", "clinicName": "Clinique Rosemont", "email": "admin@rosemont.ca", "subscriptionPlan": "TRIAL", "subscriptionStatus": "TRIALING", "trialEndsAt": "2027-01-07T00:00:00Z" }`
  - `401 Unauthorized` if no valid session cookie or Bearer token.
- `POST /api/auth/logout` (unauthenticated-safe)
  - Clears `creneaulibre_session` cookie (`Max-Age=0`, same `Path`/`SameSite`/`HttpOnly`/`Secure` attributes).
  - `204 No Content`

## 3. Services (protected)
`ServiceDto`:
`{ "id": 1, "clinicId": 1, "name": "Dental cleaning", "durationMinutes": 30 }`
- `GET /api/clinics/{clinicId}/services` -> `200 OK` `ServiceDto[]`
- `POST /api/clinics/{clinicId}/services` -> Body `{ "name": "...", "durationMinutes": 30 }` -> `201 Created` `ServiceDto`

## 4. Slots & Generated Offers (protected)
`SlotDto`:
`{ "id": 1, "clinicId": 1, "serviceId": 1, "practitionerName": "Dr. Tremblay", "startsAt": "2027-01-15T14:30:00Z", "endsAt": "2027-01-15T15:00:00Z", "status": "BOOKED" | "OPEN" | "CLAIMED" | "EXPIRED" }`

`SlotOfferDto`:
`{ "id": 10, "slotId": 1, "waitlistEntryId": 3, "patientName": "Marie Gagnon", "notifyChannel": "EMAIL" | "SMS" | "BOTH", "token": "<64-hex>", "claimUrl": "http://localhost:3000/claim/<64-hex>", "status": "PENDING" | "CLAIMED" | "EXPIRED" | "SUPERSEDED", "sentAt": "2027-01-15T13:00:00Z", "expiresAt": "2027-01-15T13:30:00Z", "claimedAt": null }`

- `GET /api/clinics/{clinicId}/slots?status=OPEN` (`status` query param optional) -> `200 OK` `SlotDto[]`
- `POST /api/clinics/{clinicId}/slots`
  - Body: `{ "serviceId": 1, "practitionerName": "Dr. Tremblay", "startsAt": "...", "endsAt": "..." }`
  - `201 Created` -> `SlotDto`
- `POST /api/clinics/{clinicId}/slots/{slotId}/cancel`
  - **Subscription check (v1.4)**: requires `ACTIVE` subscription or `TRIALING` with `trialEndsAt > now`; otherwise returns `402 SUBSCRIPTION_REQUIRED`.
  - Transitions the slot from `BOOKED` to `OPEN`, creates `PENDING` `slot_offers` (default 30 min TTL) for matching `WAITING` waitlist entries (`clinic_id` + `service_id`), and transitions those entries to `NOTIFIED`.
  - Dispatches SMS/email notifications **after transaction commit** (`AFTER_COMMIT`).
  - `200 OK` -> `{ "slot": SlotDto, "offersSent": 5 }`
- `GET /api/clinics/{clinicId}/slots/{slotId}/offers`
  - Lists generated offers for a clinic-owned slot (ordered by ascending `id`), with ready-to-share `claimUrl`.
  - `200 OK` -> `SlotOfferDto[]`
  - `403 FORBIDDEN` on foreign `{clinicId}`; `404 NOT_FOUND` if `{slotId}` does not exist or belongs to another clinic.

## 5. Waitlist (protected)
`WaitlistEntryDto`:
`{ "id": 1, "clinicId": 1, "serviceId": 1, "patientName": "Marie Gagnon", "patientEmail": "marie@example.com", "patientPhone": "+15145550199", "notifyChannel": "EMAIL" | "SMS" | "BOTH", "status": "WAITING" | "NOTIFIED" | "CLAIMED" | "CANCELLED", "consentGivenAt": "2027-01-15T12:00:00Z", "createdAt": "..." }`
- `GET /api/clinics/{clinicId}/waitlist` -> `200 OK` `WaitlistEntryDto[]`
- `POST /api/clinics/{clinicId}/waitlist`
  - Body: `{ "serviceId": 1, "patientName": "Marie Gagnon", "patientEmail": "marie@example.com", "patientPhone": "+15145550199", "notifyChannel": "BOTH" }`
  - Contact validation: `EMAIL` requires valid `patientEmail`; `SMS` requires valid `patientPhone` (normalized to E.164, e.g. `514 555-0199` -> `+15145550199`); `BOTH` requires both (`400 VALIDATION_ERROR` otherwise).
  - `201 Created` -> `WaitlistEntryDto`
- `POST /api/clinics/{clinicId}/waitlist/{entryId}/cancel`
  - Transitions a `WAITING` or `NOTIFIED` entry to `CANCELLED` and marks any of its `PENDING` offers as `EXPIRED`.
  - `200 OK` -> `WaitlistEntryDto`
  - `403 FORBIDDEN` on foreign `{clinicId}`; `404 NOT_FOUND` if `{entryId}` does not exist or belongs to another clinic; `409 WAITLIST_ENTRY_INELIGIBLE` if already `CLAIMED` or `CANCELLED`.

## 6. Public Slot Claim (unauthenticated — SMS/email link)
- `GET /api/public/offers/{token}`
  - Always returns `200 OK` if the token exists, with its effective status (`PENDING`, `CLAIMED`, `EXPIRED`, `SUPERSEDED`):
    `{ "token": "...", "status": "PENDING", "expiresAt": "...", "clinicName": "Clinique Rosemont", "serviceName": "Dental cleaning", "practitionerName": "Dr. Tremblay", "startsAt": "...", "endsAt": "..." }`
  - `404 Not Found` -> `{ "code": "OFFER_NOT_FOUND", "message": "..." }`
- `POST /api/public/offers/{token}/claim` (rate-limited: 20 req/min/IP)
  - **ACID transaction with SQL row locks (`SELECT ... FOR UPDATE` on `slots`, then `slot_offers`, then `waitlist_entries`)**:
  - Strict check priority:
    1. Unknown token -> `404 OFFER_NOT_FOUND`
    2. Offer already `CLAIMED` or `SUPERSEDED`, or slot already `CLAIMED` -> **`409 SLOT_ALREADY_CLAIMED`** (never `410`, even if `expires_at` has passed)
    3. Offer `EXPIRED`, or `now >= expires_at`, or `now >= slot.starts_at` -> **`410 OFFER_EXPIRED`**
    4. Waitlist entry `CANCELLED` or already `CLAIMED` -> **`409 WAITLIST_ENTRY_INELIGIBLE`**
  - Success: `200 OK` -> `{ "status": "CLAIMED", "slotId": 42, "startsAt": "...", "clinicName": "Clinique Rosemont" }`
  - **Re-eligibility rule (`NOTIFIED` -> `WAITING`)**: other `PENDING` offers for the same slot become `SUPERSEDED`, and any affected `NOTIFIED` waitlist entry with no remaining `PENDING` offer automatically returns to `WAITING`.

## 7. Scheduled Expiration (Backend)
- A scheduled job (`@Scheduled`, configurable interval, disabled in test profile):
  1. Marks `PENDING` `slot_offers` as `EXPIRED` when `expires_at <= now` or `slot.starts_at <= now`.
  2. Marks `OPEN` `slots` as `EXPIRED` when `starts_at <= now`.
  3. Returns `NOTIFIED` `waitlist_entries` with no remaining `PENDING` offer to `WAITING`.

## 8. Public Patient Waitlist Self-Signup (unauthenticated, CASL / Law 25)
- `GET /api/public/clinics/{slug}`
  - Returns the public clinic name, slug, and available services for the self-signup form:
    `200 OK` -> `{ "clinicName": "Clinique Rosemont", "clinicSlug": "clinique-rosemont", "services": [ { "id": 1, "name": "Consultation générale", "durationMinutes": 30 } ] }`
  - `404 NOT_FOUND` if `{slug}` does not exist.
- `POST /api/public/clinics/{slug}/waitlist` (rate-limited: 10 req/min/IP)
  - Body: `{ "serviceId": 1, "patientName": "Marie Gagnon", "patientEmail": "marie@example.com", "patientPhone": "+15145550199", "notifyChannel": "BOTH", "consent": true }`
  - Validation:
    - `consent` must be `true` (`400 VALIDATION_ERROR` otherwise) and persisted as `consent_given_at` (UTC timestamp) for CASL / Law 25 audit trail.
    - Phone numbers are validated and normalized to E.164 (`514 555-0199` -> `+15145550199`; invalid phones like `abc` -> `400 VALIDATION_ERROR`).
    - `{slug}` must exist and `serviceId` must belong to that clinic (`404 NOT_FOUND` otherwise).
    - Duplicate guard: if an active (`WAITING` or `NOTIFIED`) entry already exists for the same clinic + service with the same normalized email or E.164 phone -> `409 WAITLIST_ALREADY_JOINED`.
  - `201 Created` -> `{ "id": 12, "clinicName": "Clinique Rosemont", "serviceName": "Nettoyage dentaire", "notifyChannel": "BOTH", "status": "WAITING" }`

## 9. Billing & Stripe Subscriptions (v1.4)
Plans:
- `TRIAL`: 14-day free trial automatically granted on registration (`TRIALING`).
- `SOLO`: $29 CAD / month (`STRIPE_PRICE_ID_SOLO`).
- `CLINIC`: $49 CAD / month (`STRIPE_PRICE_ID_CLINIC`).

Configuration: `stripeConfigured: true` (and Checkout) requires `STRIPE_SECRET_KEY`, `STRIPE_WEBHOOK_SECRET`, `STRIPE_PRICE_ID_SOLO` and `STRIPE_PRICE_ID_CLINIC`. Without `STRIPE_WEBHOOK_SECRET`, a paid Checkout could never be recorded by the webhook, so billing answers `503 BILLING_NOT_CONFIGURED`.

- `GET /api/clinics/{clinicId}/billing` (protected)
  - `200 OK` -> `{ "plan": "TRIAL" | "SOLO" | "CLINIC", "status": "TRIALING" | "ACTIVE" | "PAST_DUE" | "CANCELED", "trialEndsAt": "2027-01-07T00:00:00Z", "currentPeriodEnd": null, "stripeConfigured": true, "hasCustomer": false, "activeWaitlistCount": 12, "filledSlotsThisMonth": 5 }`
  - `403 FORBIDDEN` on foreign `{clinicId}`.
- `POST /api/clinics/{clinicId}/billing/checkout` (protected)
  - Body: `{ "plan": "SOLO" | "CLINIC" }`
  - Creates a Stripe Checkout Session (`mode=subscription`, `client_reference_id=<clinicId>`, `metadata[clinicId]=<clinicId>`, `metadata[plan]=SOLO|CLINIC`, `success_url=${APP_PUBLIC_BASE_URL}/dashboard/billing?checkout=success`, `cancel_url=${APP_PUBLIC_BASE_URL}/dashboard/billing?checkout=cancel`).
  - `200 OK` -> `{ "checkoutUrl": "https://checkout.stripe.com/..." }`
  - `400 VALIDATION_ERROR` for invalid plan; `503 BILLING_NOT_CONFIGURED` if Stripe is not completely configured.
  - `409 SUBSCRIPTION_ALREADY_ACTIVE` if the clinic already has a running subscription (`ACTIVE` or `PAST_DUE`), to prevent a second billed subscription. Checked before any call to Stripe; the clinic must change plans or update payment through the Billing Portal (`POST .../billing/portal`). `TRIALING` and `CANCELED` clinics can still start a Checkout.
  - `502 BILLING_PROVIDER_ERROR` if the Stripe API call fails.
- `POST /api/clinics/{clinicId}/billing/portal` (protected)
  - Creates a Stripe Billing Portal session for the clinic's `stripe_customer_id` (`return_url=${APP_PUBLIC_BASE_URL}/dashboard/billing`).
  - `200 OK` -> `{ "portalUrl": "https://billing.stripe.com/..." }`
  - `400 BAD_REQUEST` if the clinic has no Stripe customer yet; `503 BILLING_NOT_CONFIGURED` if Stripe is not configured.
- `POST /api/webhooks/stripe` (unauthenticated, raw request body)
  - Verifies `Stripe-Signature` header (`t=...,v1=...`) using HMAC-SHA256 with `STRIPE_WEBHOOK_SECRET` and a 5-minute timestamp tolerance (`400 INVALID_SIGNATURE` if missing/invalid; `503 BILLING_NOT_CONFIGURED` if secret not configured).
  - Handles idempotently:
    - `checkout.session.completed` -> saves `stripe_customer_id`, `stripe_subscription_id`, sets `subscription_plan` (`SOLO`/`CLINIC`) and `subscription_status = 'ACTIVE'`.
    - `customer.subscription.updated` -> updates `subscription_plan`, `subscription_status` (`ACTIVE`/`PAST_DUE`/`CANCELED`/`TRIALING`), and `current_period_end`.
    - `customer.subscription.deleted` -> sets `subscription_status = 'CANCELED'`.
    - `invoice.payment_failed` -> sets `subscription_status = 'PAST_DUE'`.
  - `200 OK` -> `{ "received": true }`
