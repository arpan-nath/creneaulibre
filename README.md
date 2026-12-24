# CréneauLibre

Mini-SaaS B2B pour petites cliniques (dentistes, physios, salons) : dès qu'un rendez-vous est annulé, la liste d'attente est prévenue automatiquement par courriel ou SMS et le premier patient qui clique récupère le créneau — sans double réservation grâce aux verrous et transactions SQL.

## Stack
- **Backend** (`/backend`) : Java 21, Spring Boot, MySQL 8, Flyway, JUnit 5 / Testcontainers
- **Frontend** (`/frontend`) : Next.js (App Router), React, TypeScript, bilingue FR/EN, mobile-first
- **CI/CD** (`.github/workflows/ci.yml`) : GitHub Actions (build + tests backend, lint + build frontend sur chaque PR)

## Documentation
- [Schéma MySQL](docs/SCHEMA.sql)
- [Contrat API REST](docs/API_CONTRACT.md)

## Méthode de travail
- **1 tâche = 1 branche = 1 Pull Request**
- **TDD ciblé** : TDD strict sur la logique critique (concurrence SQL, réclamation atomique, expiration des offres), tests pragmatiques sur le CRUD et l'UI.
