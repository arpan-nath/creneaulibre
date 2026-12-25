# CréneauLibre

**Récupération automatique de rendez-vous annulés pour cliniques et salons.**

Lorsqu'un patient annule un rendez-vous à la dernière minute, CréneauLibre notifie automatiquement les patients compatibles en liste d'attente (SMS / courriel) avec un lien unique de réclamation. Le **premier clic** réserve le créneau de façon atomique — sans double réservation, même sous forte concurrence.

---

## Stack technique

| Couche | Technologies |
| --- | --- |
| **Backend** | Java 21, Spring Boot 3.5, Spring Security (JWT stateless HS256 + BCrypt), Spring Data JPA, Flyway |
| **Base de données** | MySQL 8 (schéma versionné Flyway `V1__init_schema.sql`), H2 mode MySQL pour les tests locaux rapides |
| **Frontend** | Next.js 16 (App Router, `output: "standalone"`), React 19, TypeScript strict, Tailwind CSS 4, bilingue **FR / EN**, mobile-first |
| **Qualité & CI** | 330 tests JUnit 5 / MockMvc (concurrence, expiration, `AFTER_COMMIT`, sécurité), ESLint + TypeScript + Build Next.js, GitHub Actions (H2 + MySQL 8), Docker Compose |

---

## Architecture & concurrence SQL

Le cœur critique de CréneauLibre est la réclamation concurrente d'un créneau (`POST /api/public/offers/{token}/claim`) : si 10 patients cliquent en même temps sur leur lien SMS, **exactement 1** obtient `200 OK` (`CLAIMED`) et les 9 autres reçoivent `409 SLOT_ALREADY_CLAIMED` tout en revenant automatiquement en statut `WAITING` s'ils n'ont aucune autre offre active.

```mermaid
sequenceDiagram
    participant C as Clinique (/dashboard)
    participant API as Spring Boot API
    participant DB as MySQL 8 (InnoDB)
    participant N as NotificationSender (AFTER_COMMIT)
    participant P1 as Patient #1 (/claim/:token)
    participant P2 as Patient #2 (/claim/:token)

    C->>API: POST /slots/{id}/cancel
    API->>DB: Lock slot (FOR UPDATE) -> OPEN + crée slot_offers (SecureRandom 64 hex) + waitlist NOTIFIED
    DB-->>API: COMMIT
    API-->>N: Événement AFTER_COMMIT (exécuteur borné)
    N-->>P1: Lien /claim/{token1}
    N-->>P2: Lien /claim/{token2}
    par Clic simultané
        P1->>API: POST /public/offers/{token1}/claim
        P2->>API: POST /public/offers/{token2}/claim
    end
    API->>DB: SELECT ... FOR UPDATE (slots -> slot_offers -> waitlist_entries par id)
    DB-->>P1: 200 CLAIMED (slot=CLAIMED, offer1=CLAIMED, offer2=SUPERSEDED, P2->WAITING)
    DB-->>P2: 409 SLOT_ALREADY_CLAIMED
```

### Garanties clés
- **Ordre global de verrouillage** (`slots` → `slot_offers` → `waitlist_entries` triées par `id` croissant) dans les 4 flux concurrents (`claim`, `cancelSlot`, `cancelWaitlistEntry`, `OfferExpirationService`) : aucun cycle de deadlock.
- **Priorité stricte des refus de réclamation** : `404 OFFER_NOT_FOUND` → `409 SLOT_ALREADY_CLAIMED` (même si `expires_at` est dépassé) → `410 OFFER_EXPIRED` → `409 WAITLIST_ENTRY_INELIGIBLE`.
- **Notifications `AFTER_COMMIT`** : les alertes ne partent qu'après validation réelle de la transaction SQL, sur un pool asynchrone borné (erreurs webhook isolées, aucune PII dans les logs webhook).
- **Garde-fous production (fail-fast)** : hors profils `dev`/`test`, le démarrage est refusé si `JWT_SECRET` (< 32 octets) ou `NOTIFICATION_WEBHOOK_URL` (`https://` obligatoire) est absent ou invalide.
- **Isolation multi-cliniques** : chaque route protégée vérifie l'appartenance au `clinicId` du JWT (`403 FORBIDDEN` sur clinique étrangère, `404 NOT_FOUND` sur ressource étrangère).

---

## Structure du dépôt

```text
creneaulibre/
├── backend/                  # API Spring Boot 3.5 + Flyway + 330 tests + Dockerfile
├── frontend/                 # Application Next.js 16 App Router FR/EN + Dockerfile
├── docs/
│   ├── SCHEMA.sql            # Schéma MySQL 8 de référence (6 tables)
│   └── API_CONTRACT.md       # Contrat API REST v1.2
├── .github/workflows/ci.yml  # CI GitHub Actions (Backend H2 + MySQL 8, Frontend)
├── docker-compose.yml        # Stack complète MySQL 8 + Backend + Frontend
└── .env.example              # Variables d'environnement documentées
```

---

## Démarrage rapide

### 1. Avec Docker Compose (recommandé)

```bash
cp .env.example .env
docker compose up --build
```

- Frontend : `http://localhost:3000`
- Backend API : `http://localhost:8080/api/health`
- En profil `dev` (défaut local), les liens `/claim/{token}` sont aussi consultables directement depuis le tableau de bord (`/dashboard` → panneau **Offres** d'un créneau annulé) et dans les logs backend.

> **Production** : définir un profil hors `dev`/`test` (ex. `SPRING_PROFILES_ACTIVE=prod`), un `JWT_SECRET` généré avec `openssl rand -hex 32` et une `NOTIFICATION_WEBHOOK_URL` en `https://`.

### 2. En développement local (sans Docker)

**Backend (Java 21 + Maven 3.9+)** :
```bash
cd backend
mvn -B test
# Démarrer avec MySQL 8 (profil dev) :
SPRING_PROFILES_ACTIVE=dev mvn spring-boot:run
```

**Tests Backend sur un vrai MySQL 8** :
```bash
cd backend
TEST_DB_URL='jdbc:mysql://127.0.0.1:3306/creneaulibre_test?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true' \
TEST_DB_USERNAME=creneaulibre \
TEST_DB_PASSWORD=test_password \
mvn -B test
```

**Frontend (Node 22+)** :
```bash
cd frontend
npm ci
npm run dev
```

---

## Documentation

- [Contrat API REST (v1.2)](docs/API_CONTRACT.md)
- [Schéma SQL MySQL 8](docs/SCHEMA.sql)
