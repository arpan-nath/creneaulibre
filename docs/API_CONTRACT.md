# REST API Contract — CréneauLibre (v1.3)

Local base URL: `http://localhost:8080/api`
Public frontend URL (for `claimUrl`): `http://localhost:3000` by default (configurable via `APP_PUBLIC_BASE_URL`).
Format: JSON (`Content-Type: application/json`), ISO-8601 UTC timestamps (`2027-01-15T14:30:00Z`).
CORS: allows `http://localhost:3000` by default (configurable via `CORS_ALLOWED_ORIGINS`).

## Standard Error Format
All domain and technical errors return:
`{ "code": "ERROR_CODE", "message": "Human-readable message." }`

Standard codes:
- `400`: `VALIDATION_ERROR`, `BAD_REQUEST`
- `401`: `UNAUTHORIZED`, `INVALID_CREDENTIALS`
- `403`: `FORBIDDEN`
- `404`: `NOT_FOUND`, `OFFER_NOT_FOUND`
- `409`: `CONFLICT`, `EMAIL_ALREADY_EXISTS`, `CLINIC_SLUG_EXISTS`, `SLOT_ALREADY_CLAIMED`, `WAITLIST_ENTRY_INELIGIBLE`, `WAITLIST_ALREADY_JOINED`, `SLOT_NOT_BOOKED`
- `410`: `OFFER_EXPIRED`

## 1. Health
- `GET /api/health`
  - `200 OK` -> `{ "status": "ok" }`

## 2. Clinic Authentication (JWT)
- `POST /api/auth/register`
  - Body: `{ "clinicName": "Clinique Rosemont", "email": "admin@rosemont.ca", "password": "..." }`
  - Creates the clinic, the `OWNER` user, and a default service (`Consultation générale`, 30 min).
  - `201 Created` -> `{ "token": "<jwt>", "clinicId": 1, "email": "admin@rosemont.ca" }`
  - `409 Conflict` -> `{ "code": "EMAIL_ALREADY_EXISTS", "message": "..." }` (or `CLINIC_SLUG_EXISTS`)
- `POST /api/auth/login`
  - Body: `{ "email": "admin@rosemont.ca", "password": "..." }`
  - `200 OK` -> `{ "token": "<jwt>", "clinicId": 1, "email": "admin@rosemont.ca" }`
  - `401 Unauthorized` -> `{ "code": "INVALID_CREDENTIALS", "message": "..." }`

## 3. Services (protected `Authorization: Bearer <jwt>`)
`ServiceDto`:
`{ "id": 1, "clinicId": 1, "name": "Dental cleaning", "durationMinutes": 30 }`
- `GET /api/clinics/{clinicId}/services` -> `200 OK` `ServiceDto[]`
- `POST /api/clinics/{clinicId}/services` -> Body `{ "name": "...", "durationMinutes": 30 }` -> `201 Created` `ServiceDto`

## 4. Slots & Generated Offers (protected `Authorization: Bearer <jwt>`)
`SlotDto`:
`{ "id": 1, "clinicId": 1, "serviceId": 1, "practitionerName": "Dr. Tremblay", "startsAt": "2027-01-15T14:30:00Z", "endsAt": "2027-01-15T15:00:00Z", "status": "BOOKED" | "OPEN" | "CLAIMED" | "EXPIRED" }`

`SlotOfferDto`:
`{ "id": 10, "slotId": 1, "waitlistEntryId": 3, "patientName": "Marie Gagnon", "notifyChannel": "EMAIL" | "SMS" | "BOTH", "token": "<64-hex>", "claimUrl": "http://localhost:3000/claim/<64-hex>", "status": "PENDING" | "CLAIMED" | "EXPIRED" | "SUPERSEDED", "sentAt": "2027-01-15T13:00:00Z", "expiresAt": "2027-01-15T13:30:00Z", "claimedAt": null }`

- `GET /api/clinics/{clinicId}/slots?status=OPEN` (`status` query param optional) -> `200 OK` `SlotDto[]`
- `POST /api/clinics/{clinicId}/slots`
  - Body: `{ "serviceId": 1, "practitionerName": "Dr. Tremblay", "startsAt": "...", "endsAt": "..." }`
  - `201 Created` -> `SlotDto`
- `POST /api/clinics/{clinicId}/slots/{slotId}/cancel`
  - Transitions the slot from `BOOKED` to `OPEN`, creates `PENDING` `slot_offers` (default 30 min TTL) for matching `WAITING` waitlist entries (`clinic_id` + `service_id`), and transitions those entries to `NOTIFIED`.
  - Dispatches SMS/email notifications **after transaction commit** (`AFTER_COMMIT`).
  - `200 OK` -> `{ "slot": SlotDto, "offersSent": 5 }`
- `GET /api/clinics/{clinicId}/slots/{slotId}/offers`
  - Lists generated offers for a clinic-owned slot (ordered by ascending `id`), with ready-to-share `claimUrl`.
  - `200 OK` -> `SlotOfferDto[]`
  - `403 FORBIDDEN` on foreign `{clinicId}`; `404 NOT_FOUND` if `{slotId}` does not exist or belongs to another clinic.

## 5. Waitlist (protected `Authorization: Bearer <jwt>`)
`WaitlistEntryDto`:
`{ "id": 1, "clinicId": 1, "serviceId": 1, "patientName": "Marie Gagnon", "patientEmail": "marie@example.com", "patientPhone": "+15145550199", "notifyChannel": "EMAIL" | "SMS" | "BOTH", "status": "WAITING" | "NOTIFIED" | "CLAIMED" | "CANCELLED", "createdAt": "..." }`
- `GET /api/clinics/{clinicId}/waitlist` -> `200 OK` `WaitlistEntryDto[]`
- `POST /api/clinics/{clinicId}/waitlist`
  - Body: `{ "serviceId": 1, "patientName": "Marie Gagnon", "patientEmail": "marie@example.com", "patientPhone": "+15145550199", "notifyChannel": "BOTH" }`
  - Contact validation: `EMAIL` requires `patientEmail`; `SMS` requires `patientPhone`; `BOTH` requires both (`400 VALIDATION_ERROR` otherwise).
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
- `POST /api/public/offers/{token}/claim`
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

## 8. Public Patient Waitlist Self-Signup (v1.3 — unauthenticated, CASL / Law 25)
- `AuthResponse` (`POST /api/auth/register` and `POST /api/auth/login`) also includes `clinicSlug` and `clinicName`:
  `{ "token": "<jwt>", "clinicId": 1, "clinicSlug": "clinique-rosemont", "clinicName": "Clinique Rosemont", "email": "admin@rosemont.ca" }`
- `GET /api/public/clinics/{slug}`
  - Returns the public clinic name, slug, and available services for the self-signup form:
    `200 OK` -> `{ "clinicName": "Clinique Rosemont", "clinicSlug": "clinique-rosemont", "services": [ { "id": 1, "name": "Consultation générale", "durationMinutes": 30 } ] }`
  - `404 NOT_FOUND` if `{slug}` does not exist.
- `POST /api/public/clinics/{slug}/waitlist`
  - Body: `{ "serviceId": 1, "patientName": "Marie Gagnon", "patientEmail": "marie@example.com", "patientPhone": "+15145550199", "notifyChannel": "BOTH", "consent": true }`
  - Validation:
    - `consent` must be `true` (`400 VALIDATION_ERROR` otherwise — CASL / Law 25 explicit consent).
    - Contact validation matches section 5 (`EMAIL` -> `patientEmail`, `SMS` -> `patientPhone`, `BOTH` -> both; `400 VALIDATION_ERROR` otherwise).
    - `{slug}` must exist and `serviceId` must belong to that clinic (`404 NOT_FOUND` otherwise).
    - Duplicate guard: if an active (`WAITING` or `NOTIFIED`) entry already exists for the same clinic + service with the same normalized email or phone -> `409 WAITLIST_ALREADY_JOINED`.
  - `201 Created` -> `{ "id": 12, "clinicName": "Clinique Rosemont", "serviceName": "Nettoyage dentaire", "notifyChannel": "BOTH", "status": "WAITING" }`
