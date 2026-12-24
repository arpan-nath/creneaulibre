# Contrat API REST — CréneauLibre (v1)

Base URL locale : `http://localhost:8080/api`
Format : JSON (`Content-Type: application/json`), dates en ISO-8601 UTC (`2027-01-15T14:30:00Z`).

## 1. Santé
- `GET /api/health`
  - `200 OK` -> `{ "status": "ok" }`

## 2. Authentification clinique (JWT)
- `POST /api/auth/register`
  - Body : `{ "clinicName": "Clinique Rosemont", "email": "admin@rosemont.ca", "password": "..." }`
  - `201 Created` -> `{ "token": "<jwt>", "clinicId": 1, "email": "admin@rosemont.ca" }`
- `POST /api/auth/login`
  - Body : `{ "email": "admin@rosemont.ca", "password": "..." }`
  - `200 OK` -> `{ "token": "<jwt>", "clinicId": 1, "email": "admin@rosemont.ca" }`

## 3. Créneaux (protégé `Authorization: Bearer <jwt>`)
- `GET /api/clinics/{clinicId}/slots?status=OPEN`
  - `200 OK` -> `SlotDto[]`
- `POST /api/clinics/{clinicId}/slots`
  - Body : `{ "serviceId": 1, "practitionerName": "Dr. Tremblay", "startsAt": "2027-01-15T14:30:00Z", "endsAt": "2027-01-15T15:00:00Z" }`
  - `201 Created` -> `SlotDto`
- `POST /api/clinics/{clinicId}/slots/{slotId}/cancel`
  - Passe le créneau à `OPEN` et génère les `slot_offers` pour la liste d'attente correspondante.
  - `200 OK` -> `{ "slot": SlotDto, "offersSent": 5 }`

## 4. Liste d'attente (protégé `Authorization: Bearer <jwt>`)
- `GET /api/clinics/{clinicId}/waitlist`
  - `200 OK` -> `WaitlistEntryDto[]`
- `POST /api/clinics/{clinicId}/waitlist`
  - Body : `{ "serviceId": 1, "patientName": "Marie Gagnon", "patientEmail": "marie@example.com", "patientPhone": "+15145550199", "notifyChannel": "BOTH" }`
  - `201 Created` -> `WaitlistEntryDto`

## 5. Réclamation publique d'un créneau (sans auth — lien SMS/courriel)
- `GET /api/public/offers/{token}`
  - `200 OK` -> `{ "token": "...", "status": "PENDING", "expiresAt": "...", "clinicName": "Clinique Rosemont", "serviceName": "Nettoyage dentaire", "practitionerName": "Dr. Tremblay", "startsAt": "...", "endsAt": "..." }`
  - `404 Not Found` -> `{ "code": "OFFER_NOT_FOUND", "message": "Offre introuvable." }`
- `POST /api/public/offers/{token}/claim`
  - **Transaction ACID avec verrou SQL (`SELECT ... FOR UPDATE` sur `slots`)** : garantit qu'un seul patient gagne si deux personnes cliquent en même temps.
  - `200 OK` -> `{ "status": "CLAIMED", "slotId": 42, "startsAt": "...", "clinicName": "Clinique Rosemont" }`
  - `409 Conflict` -> `{ "code": "SLOT_ALREADY_CLAIMED", "message": "Ce créneau vient tout juste d'être pris." }`
  - `410 Gone` -> `{ "code": "OFFER_EXPIRED", "message": "Cette offre a expiré." }`
