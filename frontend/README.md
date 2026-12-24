# CréneauLibre — Frontend

Next.js (App Router), React, TypeScript strict, Tailwind CSS. Node 22.13 ou plus récent.

```bash
cp .env.example .env.local   # URL de l'API
npm ci
npm run dev                  # http://localhost:3000
```

| Script | Rôle |
| --- | --- |
| `npm run lint` | ESLint |
| `npm run build` | Build de production |
| `npm start` | Sert le build |

`NEXT_PUBLIC_API_URL` est figée au moment du build. Le navigateur appelle l'API
directement : le backend doit donc autoriser l'origine du frontend (CORS).

Écrans : `/` (accueil), `/login` (connexion et inscription), `/dashboard` (tableau de bord de la clinique, session requise), `/claim/[token]` (réclamation par le patient).
Textes FR/EN : `src/i18n/dictionaries.ts`. Contrat : `../docs/API_CONTRACT.md`.
