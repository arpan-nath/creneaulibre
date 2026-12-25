# Contrat API REST — CréneauLibre (v1.2)

Base URL locale : `http://localhost:8080/api`
URL publique frontend (pour `claimUrl`) : `http://localhost:3000` par défaut (configurable via `APP_PUBLIC_BASE_URL`).
Format : JSON (`Content-Type: application/json`), dates en ISO-8601 UTC (`2027-01-15T14:30:00Z`).
CORS : autoriser `http://localhost:3000` par défaut (configurable via `CORS_ALLOWED_ORIGINS`).

## Formats d'erreur standard
Toutes les erreurs métier et techniques renvoient :
`{ "code": "ERROR_CODE", "message": "Message lisible." }`

Codes standard :
- `400` : `VALIDATION_ERROR`, `BAD_REQUEST`
- `401` : `UNAUTHORIZED`, `INVALID_CREDENTIALS`
- `403` : `FORBIDDEN`
- `404` : `NOT_FOUND`, `OFFER_NOT_FOUND`
- `409` : `CONFLICT`, `EMAIL_ALREADY_EXISTS`, `CLINIC_SLUG_EXISTS`, `SLOT_ALREADY_CLAIMED`, `WAITLIST_ENTRY_INELIGIBLE`, `SLOT_NOT_BOOKED`
- `410` : `OFFER_EXPIRED`

## 1. Santé
- `GET /api/health`
  - `200 OK` -> `{ "status": "ok" }`

## 2. Authentification clinique (JWT)
- `POST /api/auth/register`
  - Body : `{ "clinicName": "Clinique Rosemont", "email": "admin@rosemont.ca", "password": "..." }`
  - Crée la clinique, l'utilisateur `OWNER` et un service par défaut (`Consultation générale`, 30 min).
  - `201 Created` -> `{ "token": "<jwt>", "clinicId": 1, "email": "admin@rosemont.ca" }`
  - `409 Conflict` -> `{ "code": "EMAIL_ALREADY_EXISTS", "message": "..." }` (ou `CLINIC_SLUG_EXISTS`)
- `POST /api/auth/login`
  - Body : `{ "email": "admin@rosemont.ca", "password": "..." }`
  - `200 OK` -> `{ "token": "<jwt>", "clinicId": 1, "email": "admin@rosemont.ca" }`
  - `401 Unauthorized` -> `{ "code": "INVALID_CREDENTIALS", "message": "..." }`

## 3. Services (protégé `Authorization: Bearer <jwt>`)
`ServiceDto`:
`{ "id": 1, "clinicId": 1, "name": "Nettoyage dentaire", "durationMinutes": 30 }`
- `GET /api/clinics/{clinicId}/services` -> `200 OK` `ServiceDto[]`
- `POST /api/clinics/{clinicId}/services` -> Body `{ "name": "...", "durationMinutes": 30 }` -> `201 Created` `ServiceDto`

## 4. Créneaux & offres générées (protégé `Authorization: Bearer <jwt>`)
`SlotDto`:
`{ "id": 1, "clinicId": 1, "serviceId": 1, "practitionerName": "Dr. Tremblay", "startsAt": "2027-01-15T14:30:00Z", "endsAt": "2027-01-15T15:00:00Z", "status": "BOOKED" | "OPEN" | "CLAIMED" | "EXPIRED" }`

`SlotOfferDto`:
`{ "id": 10, "slotId": 1, "waitlistEntryId": 3, "patientName": "Marie Gagnon", "notifyChannel": "EMAIL" | "SMS" | "BOTH", "token": "<64-hex>", "claimUrl": "http://localhost:3000/claim/<64-hex>", "status": "PENDING" | "CLAIMED" | "EXPIRED" | "SUPERSEDED", "sentAt": "2027-01-15T13:00:00Z", "expiresAt": "2027-01-15T13:30:00Z", "claimedAt": null }`

- `GET /api/clinics/{clinicId}/slots?status=OPEN` (paramètre `status` optionnel) -> `200 OK` `SlotDto[]`
- `POST /api/clinics/{clinicId}/slots`
  - Body : `{ "serviceId": 1, "practitionerName": "Dr. Tremblay", "startsAt": "...", "endsAt": "..." }`
  - `201 Created` -> `SlotDto`
- `POST /api/clinics/{clinicId}/slots/{slotId}/cancel`
  - Passe le créneau de `BOOKED` à `OPEN` et crée les `slot_offers` (`PENDING`, expiration par défaut 30 min) pour les entrées `WAITING` correspondantes (`clinic_id` + `service_id`), en passant ces entrées à `NOTIFIED`.
  - Déclenche l'envoi de notifications (SMS/courriel) **après commit transactionnel** (`AFTER_COMMIT`).
  - `200 OK` -> `{ "slot": SlotDto, "offersSent": 5 }`
- `GET /api/clinics/{clinicId}/slots/{slotId}/offers`
  - Liste les offres générées pour un créneau appartenant à la clinique (triées par `id` ascendant), avec `claimUrl` prêt à ouvrir/copier.
  - `200 OK` -> `SlotOfferDto[]`
  - `403` si `{clinicId}` étranger ; `404` si `{slotId}` inexistant ou appartenant à une autre clinique.

## 5. Liste d'attente (protégé `Authorization: Bearer <jwt>`)
`WaitlistEntryDto`:
`{ "id": 1, "clinicId": 1, "serviceId": 1, "patientName": "Marie Gagnon", "patientEmail": "marie@example.com", "patientPhone": "+15145550199", "notifyChannel": "EMAIL" | "SMS" | "BOTH", "status": "WAITING" | "NOTIFIED" | "CLAIMED" | "CANCELLED", "createdAt": "..." }`
- `GET /api/clinics/{clinicId}/waitlist` -> `200 OK` `WaitlistEntryDto[]`
- `POST /api/clinics/{clinicId}/waitlist`
  - Body : `{ "serviceId": 1, "patientName": "Marie Gagnon", "patientEmail": "marie@example.com", "patientPhone": "+15145550199", "notifyChannel": "BOTH" }`
  - Validation contact : `EMAIL` exige `patientEmail` ; `SMS` exige `patientPhone` ; `BOTH` exige les deux (`400 VALIDATION_ERROR` sinon).
  - `201 Created` -> `WaitlistEntryDto`
- `POST /api/clinics/{clinicId}/waitlist/{entryId}/cancel`
  - Passe une entrée `WAITING` ou `NOTIFIED` à `CANCELLED` et passe ses éventuelles offres `PENDING` à `EXPIRED`.
  - `200 OK` -> `WaitlistEntryDto`
  - `403` si `{clinicId}` étranger ; `404` si `{entryId}` inexistant ou d'une autre clinique ; `409 WAITLIST_ENTRY_INELIGIBLE` si déjà `CLAIMED` ou `CANCELLED`.

## 6. Réclamation publique d'un créneau (sans auth — lien SMS/courriel)
- `GET /api/public/offers/{token}`
  - Renvoie toujours `200 OK` si le token existe, avec son statut réel (`PENDING`, `CLAIMED`, `EXPIRED`, `SUPERSEDED`) :
    `{ "token": "...", "status": "PENDING", "expiresAt": "...", "clinicName": "Clinique Rosemont", "serviceName": "Nettoyage dentaire", "practitionerName": "Dr. Tremblay", "startsAt": "...", "endsAt": "..." }`
  - `404 Not Found` -> `{ "code": "OFFER_NOT_FOUND", "message": "Offre introuvable." }`
- `POST /api/public/offers/{token}/claim`
  - **Transaction ACID avec verrou SQL (`SELECT ... FOR UPDATE` sur `slots`, puis `slot_offers`, puis `waitlist_entries`)** :
  - Priorité stricte des contrôles :
    1. Token inconnu -> `404 OFFER_NOT_FOUND`
    2. Offre déjà `CLAIMED` ou `SUPERSEDED`, ou créneau déjà `CLAIMED` -> **`409 SLOT_ALREADY_CLAIMED`** (jamais `410`, même si `expires_at` est dépassé)
    3. Offre `EXPIRED`, ou `now >= expires_at`, ou `now >= slot.starts_at` -> **`410 OFFER_EXPIRED`**
    4. Entrée liste d'attente `CANCELLED` ou déjà `CLAIMED` -> **`409 WAITLIST_ENTRY_INELIGIBLE`**
  - Succès : `200 OK` -> `{ "status": "CLAIMED", "slotId": 42, "startsAt": "...", "clinicName": "Clinique Rosemont" }`
  - **Règle de ré-éligibilité (`NOTIFIED` -> `WAITING`)** : les autres offres `PENDING` du même créneau passent à `SUPERSEDED`, et toute entrée `NOTIFIED` concernée qui n'a plus aucune autre offre `PENDING` revient automatiquement à `WAITING`.

## 7. Expiration planifiée (Backend)
- Un job planifié (`@Scheduled`, intervalle configurable, désactivable en test) :
  1. Passe à `EXPIRED` les `slot_offers` `PENDING` dont `expires_at <= now` ou `slot.starts_at <= now`.
  2. Passe à `EXPIRED` les `slots` `OPEN` dont `starts_at <= now`.
  3. Remet à `WAITING` les `waitlist_entries` `NOTIFIED` qui n'ont plus aucune offre `PENDING`.
