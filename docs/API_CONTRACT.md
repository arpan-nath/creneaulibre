# REST API Contract — CréneauLibre (v1.5)

Local base URL: `http://localhost:8080/api`
Public frontend URL (for `claimUrl`, `inviteUrl`, and Stripe redirects): `http://localhost:3000` by default (configurable via `APP_PUBLIC_BASE_URL`).
Public API base URL (for subscribable `.ics` calendar feeds, one-click unsubscribe links, and the Twilio webhook signature): `http://localhost:8080` by default (configurable via `APP_API_PUBLIC_BASE_URL`). With the `prod` profile, `APP_API_PUBLIC_BASE_URL` must be an `https://` URL; otherwise the application refuses to start.
Format: JSON (`Content-Type: application/json`), ISO-8601 UTC timestamps (`2027-01-15T14:30:00Z`).
CORS: allows `http://localhost:3000` by default with `allowCredentials: true` (explicit origins via `CORS_ALLOWED_ORIGINS`, never `*`) and methods `GET`, `POST`, `PUT`, `PATCH`, `DELETE`, `OPTIONS`. Allowed request headers: `Authorization`, `Content-Type`, `Accept`, `X-Admin-Token`.

## Standard Error Format
All domain and technical errors return:
`{ "code": "ERROR_CODE", "message": "Human-readable message." }`

Standard codes:
- `400`: `VALIDATION_ERROR`, `BAD_REQUEST`, `CONSENT_REQUIRED`, `INVALID_CONTACT`, `INVALID_SIGNATURE` (Stripe webhook)
- `401`: `UNAUTHORIZED`, `INVALID_CREDENTIALS`
- `402`: `SUBSCRIPTION_REQUIRED`
- `403`: `FORBIDDEN`, `INVALID_SIGNATURE` (Twilio webhook)
- `404`: `NOT_FOUND`, `OFFER_NOT_FOUND`, `SERVICE_NOT_FOUND`
- `405`: `METHOD_NOT_ALLOWED`
- `409`: `CONFLICT`, `EMAIL_ALREADY_EXISTS`, `CLINIC_SLUG_EXISTS`, `SLOT_ALREADY_CLAIMED`, `OFFER_NOT_CLAIMED`, `WAITLIST_ENTRY_INELIGIBLE`, `WAITLIST_ALREADY_JOINED`, `CHANNEL_OPTED_OUT`, `CHANNEL_UNAVAILABLE`, `CONTACT_NOT_PROVIDED`, `SLOT_NOT_BOOKED`, `SUBSCRIPTION_ALREADY_ACTIVE`, `ADMIN_ACCOUNT`, `INVITATION_ALREADY_PENDING`, `INVITATION_ALREADY_USED`
- `410`: `OFFER_EXPIRED`, `INVITATION_EXPIRED`
- `429`: `TOO_MANY_REQUESTS` (with `Retry-After` header in seconds)
- `502`: `BILLING_PROVIDER_ERROR`
- `503`: `BILLING_NOT_CONFIGURED`, `SERVICE_BUSY` (with `Retry-After` header in seconds)

`SERVICE_BUSY` can be answered by any route that uses the database, `GET /api/health` excepted, when the service is overloaded, after about 3 seconds:
- `503`, `Retry-After: 2`, `{ "code": "SERVICE_BUSY", "message": "Service momentanément occupé, réessayez dans quelques secondes." }`
- The request was usually not processed at all, but this is not guaranteed, as for any `5xx`: before repeating a request that creates or claims something, read its current state.

## 1. Health
- `GET /api/health`
  - `200 OK` -> `{ "status": "ok" }`

## 2. Clinic Authentication (JWT + HttpOnly Cookie — v1.5)
Protected endpoints accept authentication via **either**:
1. `Authorization: Bearer <jwt>` header (priority when present), or
2. `creneaulibre_session` `HttpOnly` cookie (`SameSite=Lax`, `Path=/api`, `Max-Age=86400`, `Secure` outside `dev`/`test` or when `APP_COOKIE_SECURE=true`).

Roles: `OWNER` (full access) and `STAFF` (day-to-day slots, waitlist, services, and calendar import/view; cannot mutate billing, manage team, change the clinic contact info, rotate calendar feed tokens, or read the audit log -> `403 FORBIDDEN`).

Every protected request validates the JWT's `(userId, clinicId)` pair against the database and applies the **current role stored in the database** (the JWT `role` claim is ignored). A token whose user no longer exists, or no longer belongs to that clinic, is rejected with `401 UNAUTHORIZED`, so removing a `STAFF` user (`DELETE /api/clinics/{clinicId}/staff/{userId}`) revokes their sessions immediately. Tokens issued before v1.5 without a `role` claim remain valid and receive the role from the database.

- `POST /api/auth/register` (rate-limited: 15 req/min/IP)
  - Body: `{ "clinicName": "Clinique Rosemont", "email": "admin@rosemont.ca", "password": "..." }`
  - Creates the clinic (with 14-day `TRIAL`/`TRIALING` subscription and a random 64-hex `calendar_feed_token`), the `OWNER` user, and a default service (`Consultation générale`, 30 min).
  - Sets `creneaulibre_session` `HttpOnly` cookie.
  - `201 Created` -> `{ "token": "<jwt>", "clinicId": 1, "clinicSlug": "clinique-rosemont", "clinicName": "Clinique Rosemont", "email": "admin@rosemont.ca", "role": "OWNER" }`
  - `409 Conflict` -> `{ "code": "EMAIL_ALREADY_EXISTS", "message": "..." }` (or `CLINIC_SLUG_EXISTS`)
- `POST /api/auth/login` (rate-limited: 15 req/min/IP)
  - Body: `{ "email": "admin@rosemont.ca", "password": "..." }`
  - Sets `creneaulibre_session` `HttpOnly` cookie.
  - `200 OK` -> `{ "token": "<jwt>", "clinicId": 1, "clinicSlug": "clinique-rosemont", "clinicName": "Clinique Rosemont", "email": "admin@rosemont.ca", "role": "OWNER" | "STAFF" }`
  - `401 Unauthorized` -> `{ "code": "INVALID_CREDENTIALS", "message": "..." }`
- `GET /api/auth/me` (protected)
  - `200 OK` -> `{ "clinicId": 1, "clinicSlug": "clinique-rosemont", "clinicName": "Clinique Rosemont", "email": "admin@rosemont.ca", "role": "OWNER" | "STAFF", "subscriptionPlan": "TRIAL", "subscriptionStatus": "TRIALING", "trialEndsAt": "2027-01-07T00:00:00Z", "address": "12, rue Masson, Montréal (QC)", "phone": "514-555-0123", "adminAccount": false }`
  - `address` and `phone` are those of the clinic, `null` when not provided (see section 13).
  - `adminAccount` (boolean, always present): whether the user's clinic is an admin account (see section 9).
  - `401 Unauthorized` if no valid session cookie or Bearer token.
- `POST /api/auth/logout` (unauthenticated-safe)
  - Clears `creneaulibre_session` cookie (`Max-Age=0`).
  - `204 No Content`

## 3. Services (protected, `OWNER` & `STAFF`)
`ServiceDto`:
`{ "id": 1, "clinicId": 1, "name": "Dental cleaning", "durationMinutes": 30, "priceCents": 12500 }` (`priceCents` is `null` when the price is not known)
- `GET /api/clinics/{clinicId}/services` -> `200 OK` `ServiceDto[]`
- `POST /api/clinics/{clinicId}/services` -> Body `{ "name": "...", "durationMinutes": 30, "priceCents": 12500 }` -> `201 Created` `ServiceDto`
  - Validation (`400 VALIDATION_ERROR` otherwise): `name` required, max 120 characters; `durationMinutes` required, 1 to 1440; `priceCents` optional (nullable), 0 to 10,000,000.
- `PUT /api/clinics/{clinicId}/services/{serviceId}`
  - Full replacement of the service: same body and validation as creation. An omitted or `null` `priceCents` removes the price.
  - `200 OK` -> `ServiceDto`
  - `403 FORBIDDEN` on foreign `{clinicId}`; `404 SERVICE_NOT_FOUND` if `{serviceId}` does not exist or belongs to another clinic.
  - Audit log (see section 12): `SERVICE_UPDATED` if `name` or `durationMinutes` changed, `SERVICE_PRICE_CHANGED` if `priceCents` changed, both if both changed, nothing if the service is unchanged.

## 4. Slots & Generated Offers (protected, `OWNER` & `STAFF`)
`SlotDto`:
`{ "id": 1, "clinicId": 1, "serviceId": 1, "practitionerName": "Dr. Tremblay", "startsAt": "2027-01-15T14:30:00Z", "endsAt": "2027-01-15T15:00:00Z", "status": "BOOKED" | "OPEN" | "CLAIMED" | "EXPIRED" }`

`SlotOfferDto`:
`{ "id": 10, "slotId": 1, "waitlistEntryId": 3, "patientName": "Marie Gagnon", "notifyChannel": "EMAIL" | "SMS" | "BOTH", "token": "<64-hex>", "claimUrl": "http://localhost:3000/claim/<64-hex>", "status": "PENDING" | "CLAIMED" | "EXPIRED" | "SUPERSEDED", "sentAt": "2027-01-15T13:00:00Z", "expiresAt": "2027-01-15T13:30:00Z", "claimedAt": null }`

- `GET /api/clinics/{clinicId}/slots?status=OPEN` (`status` query param optional) -> `200 OK` `SlotDto[]`
- `POST /api/clinics/{clinicId}/slots`
  - Body: `{ "serviceId": 1, "practitionerName": "Dr. Tremblay", "startsAt": "...", "endsAt": "..." }`
  - `201 Created` -> `SlotDto`
- `POST /api/clinics/{clinicId}/slots/{slotId}/cancel`
  - **Subscription check**: requires `ACTIVE` subscription or `TRIALING` with `trialEndsAt > now`, unless the clinic is an admin account (`adminAccount: true`, see section 9); otherwise returns `402 SUBSCRIPTION_REQUIRED`.
  - Transitions the slot from `BOOKED` to `OPEN`, creates `PENDING` `slot_offers` (default 30 min TTL) for matching `WAITING` waitlist entries (`clinic_id` + `service_id`), and transitions those entries to `NOTIFIED`.
  - Patients who already received an offer for this slot, whatever the status of that offer, are excluded: same behaviour as `cancel-preview` below.
  - Only entries with at least one chosen channel whose consent status is `OK` are matched (see section 5); each is notified on those channels only.
  - Dispatches SMS/email notifications **after transaction commit** (`AFTER_COMMIT`). The offer, the slot and the consent are checked again right before each message is sent.
  - `200 OK` -> `{ "slot": SlotDto, "offersSent": 5 }`
- `GET /api/clinics/{clinicId}/slots/{slotId}/cancel-preview`
  - Tells who `POST .../cancel` would notify if it was called now. Read-only: nothing is created, changed, locked or sent.
  - `200 OK` -> `{ "slotId": 42, "serviceId": 7, "serviceName": "Nettoyage dentaire", "waveSize": 3, "totalEligible": 5, "recipients": [ { "waitlistEntryId": 12, "patientName": "Marie Tremblay", "channel": "EMAIL" | "SMS" | "BOTH" } ] }`
  - `recipients`: **all** the eligible entries, first come first served (ascending `createdAt`, then `id`). An entry is eligible when it is `WAITING` for the same service of the same clinic, was never offered this slot, and has at least one channel of its `notifyChannel` with the consent status `OK` and a valid contact (see section 5). The cancellation applies the same rules, through the same code. Never contains the email, the phone or an offer token.
  - `channel`: where the patient would really be notified. For a patient who chose `BOTH` but can only be notified by SMS, it is `SMS`.
  - `totalEligible`: number of `recipients`, which is also the `offersSent` of an immediate cancellation.
  - `waveSize`: configured size (`OFFER_WAVE_SIZE`, default 3) of the **later** waves, sent when all the offers of the slot have expired. It does **not** limit the cancellation, which offers the slot to all the eligible patients at once: `recipients` can therefore be longer than `waveSize`.
  - Without any eligible entry, or once the slot has started (`startsAt <= now`): `"totalEligible": 0, "recipients": []`.
  - Informational: neither the status of the slot nor the subscription is checked. For a slot that is not `BOOKED`, it returns the entries that would be eligible for that slot, although `POST .../cancel` would answer `409 SLOT_NOT_BOOKED` (or `402 SUBSCRIPTION_REQUIRED` without a subscription).
  - It is a snapshot: the waitlist may change before the cancellation. The clinics of the public demo create the offers but send no message.
  - `403 FORBIDDEN` on foreign `{clinicId}`; `404 NOT_FOUND` if `{slotId}` does not exist or belongs to another clinic.
- `GET /api/clinics/{clinicId}/slots/{slotId}/offers`
  - Lists generated offers for a clinic-owned slot (ordered by ascending `id`), with ready-to-share `claimUrl`.
  - `200 OK` -> `SlotOfferDto[]`
  - `403 FORBIDDEN` on foreign `{clinicId}`; `404 NOT_FOUND` if `{slotId}` does not exist or belongs to another clinic.
- `GET /api/slots/{slotId}/deliveries` (protected, `OWNER` & `STAFF`)
  - Lists outbound notification delivery statuses for a slot belonging to the caller's clinic (resolved from the JWT).
  - `404 NOT_FOUND` if `{slotId}` does not exist or belongs to another clinic (Rule 3).
  - `200 OK` ->
```json
{
  "summary": { "pending": 1, "sent": 2, "delivered": 1, "failed": 1 },
  "items": [
    {
      "id": 42,
      "channel": "SMS",
      "recipient": { "displayName": "Alice Martin", "maskedContact": "•••-•••-1234" },
      "status": "DELIVERED",
      "updatedAt": "2027-01-15T12:00:05Z"
    },
    {
      "id": 43,
      "channel": "SMS",
      "recipient": { "displayName": "Bruno Gagnon", "maskedContact": "•••-•••-2345" },
      "status": "FAILED",
      "updatedAt": "2027-01-15T12:00:06Z",
      "errorCode": "30003"
    }
  ]
}
```
  - Status mapping: queued or retrying -> `PENDING`; `ACCEPTED` or `SENT` -> `SENT`; `DELIVERED` -> `DELIVERED`; `UNDELIVERED` or `FAILED` -> `FAILED`; cancelled -> `CANCELLED`.
  - Email stays at `SENT` once accepted by Resend (Resend webhooks are out of scope).
  - `maskedContact` is `•••-•••-1234` for a phone number and `a•••@domain` for an email (`•••@domain` if the local part has one character).
  - `errorCode` has one format: the numeric code of the carrier, as a string (e.g. `"30003"`). It is always omitted unless `status` is `FAILED` and the carrier gave a code; an application code is never returned.
  - Returns the complete list of items for the slot (no pagination). `id` is the stable, unique numeric outbox row identifier.
  - Worst-case time a row can remain `PENDING` with retries (from `application.yml` defaults): **10 min 58 s** (658 s) under max +25% exponential jitter + poll + HTTP timeouts, or **21 min 35 s** (1295 s) with `Retry-After: 5m` on all 4 retries (always capped by the 30-min offer deadline; see `docs/decisions.md`).

## 5. Waitlist (protected, `OWNER` & `STAFF`)
`WaitlistEntryDto`:
`{ "id": 1, "clinicId": 1, "serviceId": 1, "patientName": "Marie Gagnon", "patientEmail": "marie@example.com", "patientPhone": "+15145550199", "notifyChannel": "EMAIL" | "SMS" | "BOTH", "status": "WAITING" | "NOTIFIED" | "CLAIMED" | "CANCELLED", "consentGivenAt": "2027-01-15T12:00:00Z", "smsStatus": "OK", "emailStatus": "NO_CONSENT", "createdAt": "..." }`
- `smsStatus`: `"OK" | "NO_CONSENT" | "OPTED_OUT" | "UNAVAILABLE" | "NOT_PROVIDED"`. The first that applies: `NOT_PROVIDED` (no phone), `OPTED_OUT` (SMS opt-out attributed to this clinic), `UNAVAILABLE` (SMS cannot be sent to this number; neutral, shown whatever the consent), `OK` (consent recorded), `NO_CONSENT`.
- `emailStatus`: `"OK" | "NO_CONSENT" | "OPTED_OUT" | "NOT_PROVIDED"`. The first that applies: `NOT_PROVIDED` (no email), `OPTED_OUT` (unsubscribed from this clinic), `OK` (consent recorded), `NO_CONSENT`.
- **Only `OK` allows a message.**
- `consentGivenAt`: first consent recorded, whatever the channel; `null` if there is none.
- **Contact format** (creation, attestation and public signup, section 8): a phone or an email that cannot be normalized returns `400 INVALID_CONTACT`, `{ "code": "INVALID_CONTACT", "message": "Le téléphone du patient est invalide." }` (or `"Le courriel du patient est invalide."`). The phone is checked first. A blank contact counts as missing, not as invalid.
  - Phone: spaces, dashes, dots and parentheses are removed, and the number is stored in E.164.
    - North American (NANP): 10 digits, whose area code (NPA) and exchange (NXX) both start with 2 to 9, written `+1XXXXXXXXXX`, `1XXXXXXXXXX` or `XXXXXXXXXX`. For example, `(514) 555-0199` becomes `+15145550199`; `+15140550199` and `555-0199` are refused.
    - Any other country: `+`, then 8 to 15 digits, the first one from 2 to 9 (`+[2-9]...`).
  - Email: 255 characters at most, a single `@`, a domain with at least one dot and no empty part, and no space or invisible character.
- **Opt-out scope**: an opt-out is about a contact, whatever its spelling, and also applies to the entries created later.
  - **SMS: global.** All the clinics share the same Twilio sender number, so a `STOP` blocks the SMS of all of them.
  - **Email: per clinic.** The unsubscribe link only concerns the clinic that sent the email (section 8).
  - **Privacy**: a `STOP` is attributed to the clinic that sent the last SMS to the number before it; a `21610` is attributed to the clinic whose SMS was refused. Only that clinic sees `OPTED_OUT`. Every other clinic sees `UNAVAILABLE`, for existing and future entries, and all clinics see `UNAVAILABLE` if no clinic can be determined. `UNAVAILABLE` gives neither the reason, nor another clinic, nor a date. These entries are not sent SMS messages, and `cancel-preview` shows only the channels that can be used (an email may still be sent). `START`, `UNSTOP` and `YES` restore SMS sending and the statuses everywhere.
- `GET /api/clinics/{clinicId}/waitlist` -> `200 OK` `WaitlistEntryDto[]`
- `POST /api/clinics/{clinicId}/waitlist`
  - Body: `{ "serviceId": 1, "patientName": "Marie Gagnon", "patientEmail": "marie@example.com", "patientPhone": "+15145550199", "notifyChannel": "BOTH", "smsConsentAttested": true, "emailConsentAttested": true }`
  - Contact validation: `EMAIL` requires `patientEmail`; `SMS` requires `patientPhone`; `BOTH` requires both (`400 VALIDATION_ERROR` if missing). Any contact given must be valid, even if `notifyChannel` does not use it (`400 INVALID_CONTACT`, checked before the consent).
  - Consent: `smsConsentAttested` must be `true` whenever `patientPhone` is given, and `emailConsentAttested` whenever `patientEmail` is given, even for a channel that `notifyChannel` does not use (`400 CONSENT_REQUIRED` otherwise). The consent is recorded as `CLINIC_ATTESTED`, with its author.
  - A phone number or an email that opted out in this clinic stays opted out: the entry is created with the status `OPTED_OUT` for that channel. An SMS opt-out attributed to another clinic, or to no clinic, creates the entry with `smsStatus: "UNAVAILABLE"`, and still blocks the SMS.
  - `201 Created` -> `WaitlistEntryDto`
- `POST /api/clinics/{clinicId}/waitlist/{entryId}/consent`
  - The clinic attests, for an entry already on the list, that the patient agreed to be contacted on one channel.
  - Body: `{ "channel": "SMS" | "EMAIL", "consentAttested": true }`
  - `200 OK` -> `WaitlistEntryDto`
  - `400 CONSENT_REQUIRED` unless `consentAttested` is `true`; `400 VALIDATION_ERROR` without a `channel`; `400 INVALID_CONTACT` if the stored contact of this channel cannot be normalized (older entries); `403 FORBIDDEN` on foreign `{clinicId}`; `404 NOT_FOUND` if `{entryId}` does not exist or belongs to another clinic.
  - `409 WAITLIST_ENTRY_INELIGIBLE` if already `CLAIMED` or `CANCELLED`; `409 CONTACT_NOT_PROVIDED` if the entry has no contact for this channel; `409 CHANNEL_OPTED_OUT` if the patient opted out of it, in this entry or in any other of the same clinic: a clinic can never reactivate a channel. `409 CHANNEL_UNAVAILABLE`, `{ "code": "CHANNEL_UNAVAILABLE", "message": "Ce canal n'est pas disponible pour cette inscription." }`, if `smsStatus` is `UNAVAILABLE`; it does not reveal the reason.
  - The attestation never replaces the consent given by the patient in the public form: the source `PATIENT_FORM`, its text version and the existing dates are kept, and only a channel without consent gets a date. The audit log records the attestation and its author.
- `POST /api/clinics/{clinicId}/waitlist/{entryId}/cancel`
  - Transitions a `WAITING` or `NOTIFIED` entry to `CANCELLED` and marks any of its `PENDING` offers as `EXPIRED`.
  - Always erases the contact details of the entry in the same transaction: `patientName` becomes `""`, `patientEmail` and `patientPhone` become `null` (even after an opt-out, which is kept as an HMAC-SHA256 suppression in `contact_suppressions`), and the unsubscribe link of the entry stops working. The same erased values are returned by the clinic waitlist list.
  - `200 OK` -> `WaitlistEntryDto`
  - `403 FORBIDDEN` on foreign `{clinicId}`; `404 NOT_FOUND` if `{entryId}` does not exist or belongs to another clinic; `409 WAITLIST_ENTRY_INELIGIBLE` if already `CLAIMED` or `CANCELLED`.

## 6. Public Slot Claim (unauthenticated — SMS/email link)
- `GET /api/public/offers/{token}` -> `200 OK` or `404 OFFER_NOT_FOUND`
  - `200 OK` -> `{ "token": "<64-hex>", "status": "PENDING" | "CLAIMED" | "EXPIRED" | "SUPERSEDED", "expiresAt": "...", "clinicName": "Clinique Rosemont", "serviceName": "Nettoyage dentaire", "practitionerName": "Dr. Tremblay", "startsAt": "...", "endsAt": "...", "clinicAddress": "12, rue Masson, Montréal (QC)", "clinicPhone": "514-555-0123" }`
  - `clinicAddress` and `clinicPhone` are `null` when the clinic has not provided them (see section 13).
- `POST /api/public/offers/{token}/claim` (rate-limited: 20 req/min/IP)
  - ACID transaction with SQL row locks (`slots` -> `slot_offers` -> `waitlist_entries`).
  - Strict priority: `404 OFFER_NOT_FOUND` -> `409 SLOT_ALREADY_CLAIMED` -> `410 OFFER_EXPIRED` -> `409 WAITLIST_ENTRY_INELIGIBLE`.
  - `200 OK` -> `{ "status": "CLAIMED", "slotId": 1, "startsAt": "...", "clinicName": "Clinique Rosemont", "clinicAddress": "12, rue Masson, Montréal (QC)", "clinicPhone": "514-555-0123" }` (`clinicAddress` and `clinicPhone` nullable, as above)
  - Re-eligibility rule (`NOTIFIED` -> `WAITING`) when other `PENDING` offers become `SUPERSEDED`.
- `GET /api/public/offers/{token}/calendar.ics`
  - Appointment of the patient whose offer is `CLAIMED`, as an RFC 5545 `VCALENDAR` with a single `VEVENT` (`Content-Type: text/calendar; charset=utf-8`, `Cache-Control: no-store`, sent as an attachment).
  - `LOCATION` contains the address of the clinic, escaped and folded as required by RFC 5545. The property is left out when the clinic has no address.
  - `404 NOT_FOUND` if `{token}` is unknown; `409 OFFER_NOT_CLAIMED` if the slot was not claimed with this offer.

## 7. Scheduled Expiration (Backend)
- Scheduled job marks expired `PENDING` offers and `OPEN` slots as `EXPIRED` and returns `NOTIFIED` entries with no remaining `PENDING` offer to `WAITING`.
- Another scheduled job sends again the messages that failed temporarily (Loop 2, `docs/decisions.md`). It changes **no** route, field or status of this API: `offersSent` still counts the offers created, not the messages delivered, and the delivery status is not exposed to the clinics yet (Loop 3).

## 8. Public Patient Waitlist Self-Signup (unauthenticated, CASL / Law 25)
- `GET /api/public/clinics/{slug}` -> `200 OK` or `404 NOT_FOUND`
  - `200 OK` -> `{ "clinicName": "Clinique Rosemont", "clinicSlug": "clinique-rosemont", "address": "12, rue Masson, Montréal (QC)", "phone": "514-555-0123", "services": [ { "id": 1, "name": "Nettoyage dentaire", "durationMinutes": 30 } ] }` (`address` and `phone` are `null` when not provided)
- `POST /api/public/clinics/{slug}/waitlist` (rate-limited: 10 req/min/IP) -> `201 Created`, `400 VALIDATION_ERROR`, `400 INVALID_CONTACT` (same rules as in section 5), `404 NOT_FOUND`, `409 WAITLIST_ALREADY_JOINED`.
  - Records the consent (`PATIENT_FORM`) for the channels of `notifyChannel` only. An earlier opt-out still applies (SMS: from any clinic; email: from this clinic), since anyone can type the contact of somebody else. The response does not mention it.
- `GET /api/public/unsubscribe/{token}` -> `200 OK` `{ "clinicName": "Clinique Rosemont", "emailUnsubscribed": false }`, `202 UNSUBSCRIBE_RECORDED_PENDING`, `404 NOT_FOUND` or `503 SERVICE_BUSY`
  - Read-only: opening the link never unsubscribes. `{token}` comes from the link of an email (`{APP_PUBLIC_BASE_URL}/unsubscribe/{token}`).
- `POST /api/public/unsubscribe/{token}` (rate-limited: 20 req/min **per token**) -> `200 OK` `{ "clinicName": "Clinique Rosemont", "emailUnsubscribed": true }`, `202 UNSUBSCRIBE_RECORDED_PENDING`, `404 NOT_FOUND` or `503 SERVICE_BUSY`
  - Unsubscribes the email of the entry from **the clinic that sent the email only**, `clinicName`: all its entries with this email, including future ones. The other clinics can still write to the patient. Idempotent. SMS are not affected; unlike this link, an SMS `STOP` applies to all the clinics (section 15).
  - Takes effect at once: no email leaves after this answer, and `GET` says `true`. `emailStatus` and the audit log of the clinic follow about a second later.
  - `503 SERVICE_BUSY`, after 13 seconds at most, if it could not be recorded or confirmed, because the database was too busy or refused it. Safe to repeat.
  - `202 Accepted` `{ "code": "UNSUBSCRIBE_RECORDED_PENDING", "message": "Votre demande est enregistrée. Vous ne recevrez plus de courriels de cette clinique." }`, for the `POST` and then for the `GET`: the unsubscription is recorded, and the emails of this clinic to this address are already refused, but it waits behind a request about the same email that the backend does not understand, until an administrator handles it (`docs/DEPLOYMENT.md`, section 7).
    - Exactly these two fields: no `clinicName` nor `emailUnsubscribed`, and no `Retry-After`, since there is nothing to repeat. **It is a `2xx`: tell it from "done" by the status or the `code`**, not by the success of the request. "Done" is `200` with `emailUnsubscribed: true`.
    - Approved texts, to be displayed as they are. FR: "Votre demande est enregistrée. Vous ne recevrez plus de courriels de cette clinique." EN: "Your request has been recorded. You will no longer receive emails from this clinic."
    - Never answered if one of the two is not certain: `503 SERVICE_BUSY` instead.
    - If the patient has not unsubscribed, the `GET` is still `200` with `emailUnsubscribed: false`, although such a request already blocks the emails: the page shows the form, and nothing is said to be recorded.
  - The limit is counted by token, not by IP address, because mail providers send the one-click requests of many patients from a few shared addresses. `429 TOO_MANY_REQUESTS` beyond it.
  - The body is ignored: none, JSON, or the `List-Unsubscribe=One-Click` form of RFC 8058. The emails carry the headers `List-Unsubscribe: <{APP_API_PUBLIC_BASE_URL}/api/public/unsubscribe/{token}>` and `List-Unsubscribe-Post: List-Unsubscribe=One-Click`.

## 9. Billing & Stripe Subscriptions
- `GET /api/clinics/{clinicId}/billing` (protected, `OWNER` & `STAFF`) -> `200 OK` `{ "plan", "status", "trialEndsAt", "currentPeriodEnd", "stripeConfigured", "hasCustomer", "activeWaitlistCount", "filledSlotsThisMonth", "adminAccount" }` (`stripeConfigured` requires `STRIPE_SECRET_KEY`, `STRIPE_WEBHOOK_SECRET`, `STRIPE_PRICE_ID_SOLO`, `STRIPE_PRICE_ID_CLINIC`).
- `POST /api/clinics/{clinicId}/billing/checkout` (protected, **`OWNER` only** — `403 FORBIDDEN` for `STAFF`) -> Body `{ "plan": "SOLO" | "CLINIC" }` -> `200 OK` `{ "checkoutUrl" }`, `400 VALIDATION_ERROR`, `409 ADMIN_ACCOUNT`, `409 SUBSCRIPTION_ALREADY_ACTIVE`, `502 BILLING_PROVIDER_ERROR`, `503 BILLING_NOT_CONFIGURED`.
- `POST /api/clinics/{clinicId}/billing/portal` (protected, **`OWNER` only** — `403 FORBIDDEN` for `STAFF`) -> `200 OK` `{ "portalUrl" }`, `400 BAD_REQUEST`, `502 BILLING_PROVIDER_ERROR`, `503 BILLING_NOT_CONFIGURED`.
- **Admin accounts**: a non-demo clinic with an `OWNER` whose current email is listed in `ADMIN_EMAILS` (case-insensitive), the same rule as for the admin routes. A listed `STAFF` member, the contact email of the clinic and a demo clinic never make an admin account. `adminAccount` describes the clinic: it is the same for its `OWNER` and its `STAFF`. An admin account is exempt from the subscription check, whatever its subscription status; its stored plan, status and trial dates do not change. Removing the owner's email from `ADMIN_EMAILS` ends the exemption.
  - Checkout by an admin account returns `409 ADMIN_ACCOUNT` without any call to Stripe, after the checks for an invalid plan (`400`) and a demo clinic (`403`), and whether or not Stripe is configured.
    - FR: `Ce compte administrateur n'a pas besoin d'abonnement.`
    - EN: `This administrator account doesn't need a subscription.`
  - The billing portal is unchanged, so an admin account that already has a Stripe customer can still manage it.
- `POST /api/webhooks/stripe` (unauthenticated, raw body HMAC-SHA256 verification).

## 10. Staff Accounts & Team Invitations (v1.5)
- `GET /api/clinics/{clinicId}/staff` (protected, `OWNER` & `STAFF`; `403 FORBIDDEN` on foreign clinic)
  - `200 OK` -> `{ "members": [ { "id": 1, "email": "admin@rosemont.ca", "role": "OWNER", "createdAt": "..." } ], "invitations": [ { "id": 5, "email": "reception@rosemont.ca", "role": "STAFF", "status": "PENDING", "inviteUrl": "http://localhost:3000/invite/<64-hex>", "expiresAt": "...", "createdAt": "..." } ] }`
  - Note: for `STAFF` callers, `invitations` is returned as `[]` so invite tokens are never exposed to non-owners.
- `POST /api/clinics/{clinicId}/staff/invitations` (protected, **`OWNER` only** — `403 FORBIDDEN` for `STAFF`)
  - Body: `{ "email": "reception@rosemont.ca" }`
  - Validates email (`400 VALIDATION_ERROR`), rejects `409 EMAIL_ALREADY_EXISTS` if a user already has this email, rejects `409 INVITATION_ALREADY_PENDING` if an active `PENDING` unexpired invitation already exists for this clinic + email.
  - Creates a 7-day `PENDING` `STAFF` invitation.
  - `201 Created` -> `StaffInvitationDto` (with `inviteUrl`).
- `DELETE /api/clinics/{clinicId}/staff/invitations/{invitationId}` (protected, **`OWNER` only**)
  - Marks a `PENDING` invitation belonging to `{clinicId}` as `REVOKED` (`404 NOT_FOUND` if missing or foreign clinic).
  - `204 No Content`
- `DELETE /api/clinics/{clinicId}/staff/{userId}` (protected, **`OWNER` only**)
  - Removes a `STAFF` user belonging to `{clinicId}` (`400 BAD_REQUEST` if target is `OWNER` or self; `404 NOT_FOUND` if missing or foreign clinic).
  - **Immediate revocation**: every JWT of the removed user (Bearer header or `creneaulibre_session` cookie) is rejected with `401 UNAUTHORIZED` on all protected routes from the next request, because protected requests check that `(userId, clinicId)` still exists and use the current database role (see section 2). If the removed member may have copied the calendar feed URL, the `OWNER` can invalidate it with `POST /api/clinics/{clinicId}/calendar/rotate-token`.
  - `204 No Content`
- `GET /api/public/invitations/{token}` (unauthenticated)
  - `200 OK` -> `{ "clinicName": "Clinique Rosemont", "email": "reception@rosemont.ca", "role": "STAFF", "status": "PENDING" | "ACCEPTED" | "REVOKED" | "EXPIRED", "expiresAt": "..." }`
  - `404 NOT_FOUND` if token does not exist.
- `POST /api/public/invitations/{token}/accept` (unauthenticated, rate-limited: 15 req/min/IP)
  - Body: `{ "password": "..." }` (min 8 characters)
  - Atomically locks invitation (`FOR UPDATE`), checks status (`410 INVITATION_EXPIRED` if expired or `now >= expiresAt`; `409 INVITATION_ALREADY_USED` if `ACCEPTED` or `REVOKED`; `409 EMAIL_ALREADY_EXISTS` if user already exists), creates the `STAFF` user, marks invitation `ACCEPTED` (`accepted_at = now`), sets `creneaulibre_session` `HttpOnly` cookie.
  - `201 Created` -> `AuthResponse` (`{ "token": "<jwt>", "clinicId": 1, "clinicSlug": "clinique-rosemont", "clinicName": "Clinique Rosemont", "email": "reception@rosemont.ca", "role": "STAFF" }`).

## 11. Calendar Synchronization — ICS Feed & ICS Import (v1.5)
- `GET /api/clinics/{clinicId}/calendar` (protected, `OWNER` & `STAFF`)
  - `200 OK` -> `{ "feedUrl": "http://localhost:8080/api/public/calendar/<64-hex>.ics", "token": "<64-hex>", "timezone": "America/Toronto" }`
- `POST /api/clinics/{clinicId}/calendar/rotate-token` (protected, **`OWNER` only** — `403 FORBIDDEN` for `STAFF`)
  - Generates a new random 64-hex `calendar_feed_token`, immediately invalidating the previous feed URL.
  - `200 OK` -> `{ "feedUrl": "http://localhost:8080/api/public/calendar/<new-64-hex>.ics", "token": "<new-64-hex>", "timezone": "America/Toronto" }`
- `GET /api/public/calendar/{token}.ics` (unauthenticated)
  - Returns `200 OK` with `Content-Type: text/calendar; charset=utf-8` and `Cache-Control: no-store`.
  - Valid RFC 5545 `VCALENDAR` containing `VEVENT` items for the clinic's `BOOKED`, `OPEN`, and `CLAIMED` slots (deterministic `UID:slot-<id>@creneaulibre`, UTC `DTSTART`/`DTEND`, `SUMMARY`, `DESCRIPTION`, `X-WR-CALNAME`, `X-WR-TIMEZONE`).
  - `404 NOT_FOUND` if `{token}` is unknown or rotated.
- `POST /api/clinics/{clinicId}/calendar/import-ics` (protected, `OWNER` & `STAFF`)
  - Body: `{ "serviceId": 1, "practitionerName": "Dr. Tremblay", "icsContent": "BEGIN:VCALENDAR\r\n..." }` (`icsContent` max 256 KB; `practitionerName` optional fallback if event `SUMMARY` is present).
  - Parses `VEVENT` blocks (`DTSTART`, `DTEND` supporting UTC `Z`, `TZID=...`, and floating local timestamps in the clinic's timezone), creates `BOOKED` slots for valid future events (`endsAt > startsAt > now`), skipping exact duplicates (same clinic + service + practitioner + `startsAt` + `endsAt`) and past events.
  - `200 OK` -> `{ "importedCount": 4, "skippedDuplicates": 1, "skippedPast": 2, "slots": SlotDto[] }`
  - `400 VALIDATION_ERROR` if `icsContent` is empty, exceeds 256 KB, or is not a valid `VCALENDAR`; `404 NOT_FOUND` if `serviceId` does not belong to `{clinicId}`.

## 12. Audit Log (protected, `OWNER` only)
`AuditLogDto`:
`{ "id": 42, "action": "SERVICE_PRICE_CHANGED", "entityType": "SERVICE", "entityId": 1, "actorUserId": 1, "actorEmail": "admin@rosemont.ca", "actorRole": "OWNER" | "STAFF", "metadata": { "oldPriceCents": 10000, "newPriceCents": 12500, "serviceName": "Dental cleaning" }, "createdAt": "2027-01-15T12:00:00Z" }`
- `GET /api/v1/audit-logs?action=SLOT_CREATED&entityType=SLOT&from=...&to=...&page=0&size=25` (all query params optional)
  - Always scoped to the clinic of the token: there is no `{clinicId}` in the path.
  - `action`, `entityType`: exact match; an unknown value returns an empty page.
  - `from`, `to`: ISO-8601 UTC instants (`2027-01-15T14:30:00Z`), both inclusive, compared with `createdAt`.
  - `page`: zero-based, default `0`. `size`: default `25`, max `100`; larger values are capped to `100`, and the response returns the applied `size`.
  - `200 OK` -> `{ "items": AuditLogDto[], "page": 0, "size": 25, "totalElements": 1, "totalPages": 1 }`, newest first (descending `createdAt`, then descending `id`).
  - `400 BAD_REQUEST` if `from` or `to` is not a valid instant, `page` is negative, too large or not an integer, or `size` is less than 1 or not an integer; `401 UNAUTHORIZED` without a valid session; `403 FORBIDDEN` for `STAFF`.
- Recorded actions, by `entityType`:
  - `SLOT`: `SLOT_CREATED` (including each slot imported from an `.ics` file), `SLOT_CANCELLED`
  - `STAFF_INVITATION`: `STAFF_INVITED`, `STAFF_INVITATION_REVOKED`, `STAFF_INVITATION_ACCEPTED`
  - `USER`: `STAFF_REMOVED`
  - `SERVICE`: `SERVICE_CREATED`, `SERVICE_UPDATED`, `SERVICE_PRICE_CHANGED`
  - `WAITLIST_ENTRY`: `WAITLIST_ENTRY_DELETED` (entry cancelled by the clinic, see section 5), `WAITLIST_CONSENT_RECORDED` (patient added by the clinic), `WAITLIST_CONSENT_ATTESTED` (consent attested later), and the choices of the patient:
    - `WAITLIST_SMS_OPTED_OUT`: replied `STOP` or a similar keyword (section 15)
    - `WAITLIST_SMS_OPTED_IN`: replied `START` or a similar keyword
    - `WAITLIST_SMS_CARRIER_OPT_OUT_21610`: Twilio refused a message with the error `21610`
    - `WAITLIST_EMAIL_UNSUBSCRIBED`: used the unsubscribe link of an email (section 8)
  - `CLINIC`: `CLINIC_CONTACT_UPDATED` (`entityId` is the `clinicId`, see section 13)
- `metadata` depends on the action, and is `null` when there is none. It never contains secrets (passwords, tokens, invitation links) or patient data. For service updates:
  - `SERVICE_UPDATED`: `serviceName` (current name) and only the changed pairs among `oldName`/`newName` and `oldDurationMinutes`/`newDurationMinutes`; never the price.
  - `SERVICE_PRICE_CHANGED`: `oldPriceCents`, `newPriceCents` (`null` for no price) and `serviceName`.
- For `WAITLIST_CONSENT_RECORDED`, `metadata` is `{ "serviceId": 1, "consentSource": "CLINIC_ATTESTED", "consentTextVersion": "2026-12-31.v1", "channels": ["EMAIL", "SMS"] }`; for `WAITLIST_CONSENT_ATTESTED`, `{ "channel": "SMS", "consentSource": "CLINIC_ATTESTED", "consentTextVersion": "2026-12-31.v1" }`.
- For the four choices of the patient, `metadata` is exactly `{ "source": "TWILIO_WEBHOOK", "channel": "SMS" }` (`WAITLIST_SMS_OPTED_OUT`, `WAITLIST_SMS_OPTED_IN`), `{ "source": "TWILIO_21610", "channel": "SMS" }` (`WAITLIST_SMS_CARRIER_OPT_OUT_21610`) or `{ "source": "PUBLIC_UNSUBSCRIBE", "channel": "EMAIL" }` (`WAITLIST_EMAIL_UNSUBSCRIBED`), without any personal data. `entityType` is `WAITLIST_ENTRY`, `entityId` the id of the entry, and the `actor*` fields are always `null`. There is one log per entry that really changed, in the log of its own clinic: a repeated request adds none. For SMS, only the clinic that sees `OPTED_OUT` gets the opt-out and opt-in audit events; clinics that see `UNAVAILABLE` get none.
- For `CLINIC_CONTACT_UPDATED`, `metadata` is `{ "addressSet": true, "phoneSet": false, "fieldsChanged": ["phone"] }`: whether each value is set after the update, and which ones changed. It never contains the address nor the phone themselves.
- The three `actor*` fields are `null` when nobody was signed in, and for the choices of the patient. `actorUserId` also becomes `null` once the user is removed; `actorEmail` and `actorRole` are kept.
- **Append-only**: logs are written in the same transaction as the operation they describe, and no route can create, change or delete one. For an `OWNER`, `POST`, `PUT`, `PATCH` and `DELETE` on `/api/v1/audit-logs` return `405 METHOD_NOT_ALLOWED`.

## 13. Clinic Contact Info (protected, `OWNER` only)
The optional address and phone are shown to the patients (sections 6 and 8) and to the team (`GET /api/auth/me`, section 2).
- `PATCH /api/clinics/{clinicId}/contact`
  - Body: `{ "address": "12, rue Masson, Montréal (QC)", "phone": "514-555-0123" }`, both optional:
    - a field **absent** from the JSON is left unchanged;
    - a field that is `null`, or blank once trimmed, is cleared (`null`);
    - any other value is trimmed, then stored.
  - Control characters (`\r`, `\n`, tab, `\u0000`, DEL and any other `\p{Cc}`) are refused in both fields, with `400 VALIDATION_ERROR` and nothing changed. This is checked on the value as received, before trimming: a leading or trailing line break is refused, not trimmed.
  - Validation, after trimming (`400 VALIDATION_ERROR` otherwise, and nothing is changed): `address` max 255 characters, `phone` max 40 characters. The format of the phone is free.
  - `200 OK` -> `{ "clinicId": 1, "address": "12, rue Masson, Montréal (QC)", "phone": "514-555-0123" }`, with the values stored after the update.
  - `401 UNAUTHORIZED` without a valid session; `403 FORBIDDEN` for `STAFF` and on foreign `{clinicId}`.
  - Audit log (see section 12): `CLINIC_CONTACT_UPDATED`, or nothing if neither value changed.

## 14. Admin Usage Statistics (administrators only)
- `GET /api/admin/stats` (rate-limited: 30 req/min/IP by default, `ADMIN_RATE_LIMIT_PER_MINUTE`)
  - Two credentials are accepted. The `X-Admin-Token` header has priority: when it is present, even blank, it alone decides and any session is ignored.
    1. **`X-Admin-Token` header present**:
       - equal to an `ADMIN_STATS_TOKEN` of at least 32 characters -> `200 OK`, even without a session or with a stale cookie;
       - otherwise -> `404 NOT_FOUND`: wrong or blank header, or any value when `ADMIN_STATS_TOKEN` is unset, blank or shorter than 32 characters (it is then ignored), whether the caller is anonymous or authenticated, administrators included.
    2. **No `X-Admin-Token` header**: the session decides (`Authorization: Bearer <jwt>` or `creneaulibre_session` cookie, checked as in section 2):
       - no valid session (anonymous, malformed, invalid or expired JWT, or deleted user) -> `401 UNAUTHORIZED`;
       - valid session of a user whose **current** email in the database is listed in `ADMIN_EMAILS` (comma-separated, case-insensitive), whose current role is `OWNER` and whose clinic is not a demo -> `200 OK`;
       - any other valid session -> `404 NOT_FOUND`, including a listed `STAFF` member and the listed `OWNER` of a demo clinic.
  - Emails are not verified at registration: `ADMIN_EMAILS` must only list accounts that already exist, and that are `OWNER`s of non-demo clinics. Otherwise, whoever registers a listed email becomes an administrator. At startup, the backend logs a warning for each entry without such an account, by its position in the list and without the email.
  - Emails are compared without any Unicode normalization: a look-alike of a listed email gives no access.
  - `429 TOO_MANY_REQUESTS`: the limit is shared by all the methods and paths under `/api/admin`, and is checked before the credentials: every `200`, `401` and `404` counts, and beyond the limit even an administrator gets a `429`. CORS preflights and refused origins are answered earlier and do not count.
  - `401 UNAUTHORIZED`: same response as the other protected routes, `{ "code": "UNAUTHORIZED", "message": "Authentification requise : jeton absent, invalide ou expiré." }` with `WWW-Authenticate: Bearer`.
  - `404 NOT_FOUND`: same body as an unknown route, `{ "code": "NOT_FOUND", "message": "Ressource introuvable." }`, without `WWW-Authenticate`. Never `403`.
  - These `401` and `404` apply to any method and any path under `/api/admin`, so that they never reveal which routes exist.
  - `200 OK` ->
```json
{
  "generatedAt": "2026-12-30T15:00:00Z",
  "totals": { "realClinics": 1, "internalClinics": 0, "activeDemoClinics": 3 },
  "demoSessions": {
    "last7Days": 6,
    "last30Days": 18,
    "daily": [
      { "date": "2026-12-01", "sessions": 0 },
      { "date": "2026-12-30", "sessions": 3 }
    ]
  },
  "realClinics": [
    {
      "id": 4,
      "name": "Clinique Rosemont",
      "slug": "clinique-rosemont",
      "createdAt": "2026-12-28T14:00:00Z",
      "plan": "SOLO",
      "subscriptionStatus": "TRIALING",
      "users": 1,
      "services": 2,
      "slots": 5,
      "waitlistEntries": 3,
      "offersSent": 4,
      "offersClaimed": 1,
      "lastActivityAt": "2026-12-30T12:00:00Z"
    }
  ],
  "internalClinics": []
}
```
- `demoSessions` counts the successful `POST /api/auth/demo` per calendar day in `America/Toronto`, and is kept after the demo clinics are deleted.
  - `daily[].date` is a `YYYY-MM-DD` calendar date in `America/Toronto`, the same timezone as the one used to increment the counter. It is not a UTC instant: do not convert it to another timezone.
  - `daily` always has **30 entries** (shortened above): consecutive days in ascending order, ending today, with `0` for the days without any demo.
  - `last7Days` and `last30Days` include today.
- `totals.activeDemoClinics`: demo clinics not deleted yet. Demo clinics appear nowhere else.
- `internalClinics`: non-demo clinics with at least one `OWNER` listed in `ADMIN_EMAILS`; a listed `STAFF` member does not count. `realClinics`: all the other non-demo clinics. Both have the same shape, and are sorted by descending `lastActivityAt`, then descending `id`.
- `plan`: `TRIAL`, `SOLO` or `CLINIC`. `subscriptionStatus`: `TRIALING`, `ACTIVE`, `PAST_DUE` or `CANCELED`.
- `offersSent`: all the offers of the clinic, whatever their status. `offersClaimed`: those with the `CLAIMED` status.
- `lastActivityAt`: latest of the creation of the clinic, the creation or update of a slot, the creation of a waitlist entry, the sending or claim of an offer, and the audit log. Never `null`.
- `smsLatency` (optional query param `?window=7d|30d`, default `7d`; invalid value -> `400 INVALID_PARAMETER`):
  - `{ "window": "7d", "count": 20, "p50Ms": 11000, "p95Ms": 20900, "under30sPct": 90.0, "failedPct": 5.0, "queueP50Ms": 1000, "queueP95Ms": 1900, "carrierP50Ms": 10000, "carrierP95Ms": 19000, "unresolvedCount": 0 }`
  - Measured on delivered SMS rows (`channel = 'SMS'`, `delivery_status = 'DELIVERED'`) from outbox `created_at` to `delivered_at`, split into queue time (`created_at -> provider_accepted_at`) and carrier time (`provider_accepted_at -> delivered_at`).
  - Uses deterministic nearest-rank percentiles (`ceil((p / 100) * n) - 1` on sorted samples). `count` and the percentiles are those of the delivered SMS.
  - `under30sPct`: SMS delivered in 30 seconds or less (`<= 30000 ms`), divided by all the SMS with a final status, the failed ones included (UNDELIVERED, FAILED, or a sending that failed). `failedPct`: failed SMS, divided by the same total. The window is on the creation of the row, stored to the microsecond. Target: 95% under 30 seconds.
  - `unresolvedCount`: SMS rows that the reconciliation gave up, without a final status. Counted from the database, over all windows.
  - All percentile and percentage fields are `null` when no SMS has a final status. Aggregates only; never per patient.
- `fillByCancellation` (same optional query param `?window=7d|30d`, default `7d`; any other value -> `400 INVALID_PARAMETER`):
  - `{ "window": "7d", "totalCancelled": 4, "filled": 2, "unfilled": 2, "fillRatePct": 50.0, "byHour": [ { "hour": 0, "cancelled": 0, "filled": 0, "fillRatePct": null } ], "byLeadTime": [ { "bucket": "LT_2H", "cancelled": 1, "filled": 0, "fillRatePct": 0.0, "eligibleCancelled": 1 } ], "fillRateGe2hPct": 66.7, "eligibleCancelled": 2, "fillRateGe2hEligiblePct": 100.0 }`
  - A cancellation is a `SLOT_CANCELLED` audit entry. The window is the rolling 7 or 30 days before the request, on the time of the cancellation. The start of the window is included and the time of the request is excluded. Each slot counts once: if it has several cancellation audits, the latest one dated before the request is used (latest `created_at`, then highest audit `id`). Demo clinics are left out.
  - **Filled**: the cancelled slot is now `CLAIMED`, that is, a waitlist offer for it was claimed. Otherwise it is unfilled (`OPEN`, or `EXPIRED` at the start of the appointment).
  - A slot cancelled at or after the start of its appointment is not counted.
  - `byHour`: always the 24 hours, hour 0 to 23, of the cancellation in the time zone of the clinic (`clinics.timezone`).
  - `byLeadTime`: always the 4 buckets, in this order: `LT_2H` (less than 2 h), `H2_6` (2 h included, less than 6 h), `H6_24` (6 h included, less than 24 h), `GE_24H` (24 h or more). The lead time is the time from the cancellation to the start of the appointment.
  - Every `fillRatePct` is filled / cancelled * 100, rounded to one decimal, and `null` when `cancelled` is 0.
  - `fillRateGe2hPct`: the same rate over the cancellations at least 2 hours ahead (`H2_6`, `H6_24`, `GE_24H`). Target: 40%.
  - `eligibleCancelled` (top level): cancellations made at least 2 hours ahead whose slot has at least one offer in `slot_offers`, whatever the status of the offer. `fillRateGe2hEligiblePct`: filled slots among these eligible slots divided by `eligibleCancelled`, `null` when it is 0.
  - Each bucket of `byLeadTime`, including `LT_2H`, has `eligibleCancelled`: the slots of that bucket with at least one offer. A slot counts once, even when several offers were created for it.
  - Aggregates over all the non-demo clinics; never a clinic name, a clinic id or patient data.
- **No personal data**: the response never contains the name, email, phone or offer token of a patient, nor the email of a user.

## 15. Twilio Inbound SMS Webhook (unauthenticated, signed by Twilio)
- `POST /api/webhooks/twilio/sms` (`application/x-www-form-urlencoded`)
  - **Configuration**: in the Twilio Console, open the phone number (or its Messaging Service) and set "A message comes in" to **Webhook**, `https://api.creneaulibre.ca/api/webhooks/twilio/sms`, **HTTP POST**.
  - The `X-Twilio-Signature` header is checked with `TWILIO_AUTH_TOKEN`. The signed URL is `TWILIO_SMS_WEBHOOK_URL` if it is set; otherwise `APP_API_PUBLIC_BASE_URL` followed by the path when the request comes through a reverse proxy (`Forwarded` or `X-Forwarded-*` header), and the URL of the request without one.
  - `403 INVALID_SIGNATURE` if the signature is missing or invalid, or if `TWILIO_AUTH_TOKEN` is not set.
  - `OptOutType`, which Twilio adds when Advanced Opt-Out recognizes a keyword, prevails over the `Body`: `STOP` opts out, `START` opts in, `HELP` changes nothing. Customized keywords therefore work too.
  - Without `OptOutType`, or with another value, the `Body` must be exactly one keyword, in any case, with or without accents and surrounding spaces:
    - `STOP`, `ARRET` (`ARRÊT`), `UNSUBSCRIBE`, `END`, `QUIT`, `CANCEL`, `STOPALL`, `REVOKE`, `OPTOUT`: opts out all the entries of the `From` number, in all the clinics.
    - `START`, `UNSTOP`, `YES`: cancels that SMS opt-out, in all the clinics, unless it was received before the last one. It neither creates a consent nor affects emails.
    - Anything else is ignored.
  - `200 OK`, `Content-Type: text/xml;charset=UTF-8`, `<Response></Response>`. The choice is recorded, without waiting for the messages being sent: no SMS leaves after the answer to a `STOP`. `smsStatus` and the audit log follow about a second later, and so does the effect of `START`. Twilio itself replies to the keywords that it knows. `ARRET` must be added to its Advanced Opt-Out for the patient to get a confirmation; the opt-out is recorded anyway.
  - `503 SERVICE_BUSY`, after 13 seconds at most (Twilio waits for 15), if the opt-out or the opt-in could not be recorded, because the database was too busy or refused it. Twilio does not repeat the request by default: for an opt-out, the backend logs `STOP_NOT_RECORDED` and alerts the administrators.
- When the Twilio API directly refuses a message with the error `21610` (the recipient opted out), the opt-out is recorded in the same way, with the audit action `WAITLIST_SMS_CARRIER_OPT_OUT_21610`.

## 16. Twilio Delivery Status Webhook (unauthenticated, signed by Twilio)
- `POST /api/webhooks/twilio/status` (`application/x-www-form-urlencoded`)
  - **Configuration**: `StatusCallback` (`${APP_API_PUBLIC_BASE_URL}/api/webhooks/twilio/status#rc=3&rp=ct,rt,5xx`) is set per message on every outbound Twilio SMS request, only when `APP_API_PUBLIC_BASE_URL` is a public `https://` address; **no Twilio Console configuration change is needed**. The fragment asks Twilio to retry the callback up to 3 times on a connection failure, a read timeout or a 5xx; Twilio does not include the fragment in the signature.
  - `X-Twilio-Signature` is verified with `TWILIO_AUTH_TOKEN` using the same verifier as `/api/webhooks/twilio/sms` (against `APP_API_PUBLIC_BASE_URL + path` when proxied, or the request URL directly). Missing or invalid signature -> `403 INVALID_SIGNATURE`.
  - **Idempotent and monotonic**: `ACCEPTED -> SENT -> (DELIVERED | UNDELIVERED | FAILED)`. Out-of-order callbacks never downgrade a higher/terminal status (e.g. a late `sent` never overwrites `DELIVERED`), and duplicates are no-ops.
  - Unknown `MessageSid` -> `200 OK` with no PII logged; counted, and logged once every 100 times without the SID.
  - A row that is no longer `SENT` (cancelled) is never updated.
  - `ErrorCode=21610` (the recipient opted out) records the carrier opt-out in the inbox, as when Twilio refuses the sending.
  - Busy database / pool timeout -> `503 SERVICE_BUSY` with `Retry-After: 2`. Twilio retries it thanks to the connection overrides above; without them, Twilio does not retry a 5xx by default. The reconciliation job is the safety net: it reads from Twilio the status of the SMS still without a final status (see `docs/decisions.md`).
  - `UNDELIVERED` or `FAILED` records the sanitized numeric `ErrorCode` (never the message body or phone number) and feeds the grouped `NOTIFICATION_DELIVERY_FAILED` ops alert once per transition.
