# Contrat API REST — CréneauLibre (v1.1)

Base URL locale : `http://localhost:8080/api`
Format : JSON (`Content-Type: application/json`), dates en ISO-8601 UTC (`2027-01-15T14:30:00Z`).
CORS : autoriser `http://localhost:3000` par défaut (configurable via `CORS_ALLOWED_ORIGINS`).

## Formats d'erreur standard
Toutes les erreurs métier renvoient :
`{ "code": "ERROR_CODE", "message": "Message lisible." }`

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

## 4. Créneaux (protégé `Authorization: Bearer <jwt>`)
`SlotDto`:
`{ "id": 1, "clinicId": 1, "serviceId": 1, "practitionerName": "Dr. Tremblay", "startsAt": "2027-01-15T14:30:00Z", "endsAt": "2027-01-15T15:00:00Z", "status": "BOOKED" | "OPEN" | "CLAIMED" | "EXPIRED" }`
- `GET /api/clinics/{clinicId}/slots?status=OPEN` (paramètre `status` optionnel) -> `200 OK` `SlotDto[]`
- `POST /api/clinics/{clinicId}/slots`
  - Body : `{ "serviceId": 1, "practitionerName": "Dr. Tremblay", "startsAt": "...", "endsAt": "..." }`
  - `201 Created` -> `SlotDto`
- `POST /api/clinics/{clinicId}/slots/{slotId}/cancel`
  - Passe le créneau de `BOOKED` à `OPEN` et crée les `slot_offers` (`PENDING`, expiration par défaut 30 min) pour les entrées `WAITING` correspondantes (`clinic_id` + `service_id`), en passant ces entrées à `NOTIFIED`.
  - `200 OK` -> `{ "slot": SlotDto, "offersSent": 5 }`

## 5. Liste d'attente (protégé `Authorization: Bearer <jwt>`)
`WaitlistEntryDto`:
`{ "id": 1, "clinicId": 1, "serviceId": 1, "patientName": "Marie Gagnon", "patientEmail": "marie@example.com", "patientPhone": "+15145550199", "notifyChannel": "EMAIL" | "SMS" | "BOTH", "status": "WAITING" | "NOTIFIED" | "CLAIMED" | "CANCELLED", "createdAt": "..." }`
- `GET /api/clinics/{clinicId}/waitlist` -> `200 OK` `WaitlistEntryDto[]`
- `POST /api/clinics/{clinicId}/waitlist`
  - Body : `{ "serviceId": 1, "patientName": "Marie Gagnon", "patientEmail": "marie@example.com", "patientPhone": "+15145550199", "notifyChannel": "BOTH" }`
  - `201 Created` -> `WaitlistEntryDto`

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
