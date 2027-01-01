# CréneauLibre — Frontend

Next.js (App Router, `output: "standalone"`), React, strict TypeScript, Tailwind CSS. Requires Node 22.13 or newer.

```bash
cp .env.example .env.local   # API base URL
npm ci
npm run dev                  # http://localhost:3000
```

| Script / Command | Purpose |
| --- | --- |
| `npm run lint` | ESLint |
| `npm test` | Unit and component tests (Vitest, React Testing Library) |
| `npx next typegen && npx tsc --noEmit` | TypeScript typecheck |
| `npm run build` | Production standalone build |
| `node .next/standalone/server.js` | Serve the standalone production build |

`NEXT_PUBLIC_API_URL` is baked in at build time. The browser calls the API directly, so the backend must allow the frontend origin via CORS, with credentials.

Authentication relies on the `creneaulibre_session` HttpOnly cookie set by the API: every request is sent with `credentials: "include"`, and no token is ever stored in `localStorage` or sent in an `Authorization` header. The session is read once per page load from `GET /api/auth/me` and kept in memory (`src/lib/session.ts`).

Pages: `/` (landing), `/login` (sign in & register), `/dashboard` (clinic dashboard, auth required), `/dashboard/billing` (subscription status, plans and Stripe checkout/portal, auth required), `/dashboard/team` (members and invitations, auth required), `/dashboard/calendar` (`.ics` feed and import, auth required), `/dashboard/audit` (audit log, clinic owner only), `/invite/[token]` (public team invitation page), `/claim/[token]` (public patient claim page), `/waitlist/[clinicSlug]` (public patient waitlist sign-up), `/unsubscribe/[token]` (public email unsubscribe page).
EN/FR copy: `src/i18n/dictionaries.ts`. API contract: `../docs/API_CONTRACT.md`.
