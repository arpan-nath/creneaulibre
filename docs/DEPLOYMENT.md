# Production Deployment Guide — CréneauLibre (`creneaulibre.ca`)

This guide deploys **CréneauLibre** (MySQL 8 + Spring Boot API + Next.js frontend) on **Railway** and connects your custom domain (`creneaulibre.ca` + `api.creneaulibre.ca`) through **Cloudflare DNS**.

Using subdomains of the same apex domain (`creneaulibre.ca` and `api.creneaulibre.ca`) keeps the `HttpOnly; SameSite=Lax; Secure` session cookie working across browser requests without third-party cookie restrictions.

---

## 1. Register `creneaulibre.ca` & Point DNS to Cloudflare

1. Buy `creneaulibre.ca` from a CIRA-accredited `.ca` registrar (e.g., Porkbun, Namecheap, or WHC).
2. In [Cloudflare](https://dash.cloudflare.com/), click **Add a site** → `creneaulibre.ca` (Free plan).
3. Replace your registrar's nameservers with the two nameservers Cloudflare gives you.
4. Wait for Cloudflare to show the zone as **Active**.

---

## 2. Create the Railway Project (3 Services)

In [Railway](https://railway.com/), click **New Project** and create three services inside the same project:

### Service A — MySQL 8
1. Click **+ Create** → **Database** → **Add MySQL**.
2. Railway automatically provisions `MYSQLHOST`, `MYSQLPORT`, `MYSQLDATABASE`, `MYSQLUSER`, and `MYSQLPASSWORD`.

### Service B — Backend (`api.creneaulibre.ca`)
1. Click **+ Create** → **GitHub Repo** → select `arpan-nath/creneaulibre`.
2. Open **Settings** → **Source** → set **Root Directory** to `backend`.
   - Railway automatically picks up `backend/railway.json` (`Dockerfile` build + `/api/health` healthcheck).
3. Open **Variables** and add:

```env
SPRING_PROFILES_ACTIVE=prod
SERVER_FORWARD_HEADERS_STRATEGY=native
APP_COOKIE_SECURE=true
RATE_LIMIT_ENABLED=true

# Database (Railway variable references to Service A)
DB_URL=jdbc:mysql://${{MySQL.MYSQLHOST}}:${{MySQL.MYSQLPORT}}/${{MySQL.MYSQLDATABASE}}?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true
DB_USERNAME=${{MySQL.MYSQLUSER}}
DB_PASSWORD=${{MySQL.MYSQLPASSWORD}}

# Generate locally with: openssl rand -hex 32
JWT_SECRET=<your-64-char-random-hex-secret>
JWT_EXPIRATION=24h

# Custom domain origins
CORS_ALLOWED_ORIGINS=https://creneaulibre.ca
APP_PUBLIC_BASE_URL=https://creneaulibre.ca
APP_API_PUBLIC_BASE_URL=https://api.creneaulibre.ca

# Notifications (outside dev/test, configure Twilio + Resend OR an https:// NOTIFICATION_WEBHOOK_URL)
# Initial smoke test only, before Twilio/Resend keys exist: NOTIFICATION_ALLOW_LOG_FALLBACK=true
# (default false). Notifications are then only written to the logs, not sent. Remove it once a provider is configured.
TWILIO_ACCOUNT_SID=<AC...>
TWILIO_AUTH_TOKEN=<your-twilio-auth-token>
TWILIO_FROM_NUMBER=<+1514xxxxxxx>
# Optional: only if the webhook configured in Twilio is not $APP_API_PUBLIC_BASE_URL/api/webhooks/twilio/sms
# TWILIO_SMS_WEBHOOK_URL=https://api.creneaulibre.ca/api/webhooks/twilio/sms
RESEND_API_KEY=<re_...>
RESEND_FROM_EMAIL=CréneauLibre <offres@creneaulibre.ca>

# Stripe Billing (optional at first; required to enable Checkout/Portal/Webhooks)
STRIPE_SECRET_KEY=<sk_live_... or sk_test_...>
STRIPE_WEBHOOK_SECRET=<whsec_...>
STRIPE_PRICE_ID_SOLO=<price_...>
STRIPE_PRICE_ID_CLINIC=<price_...>
```

4. In **Settings** → **Networking** → **Custom Domain**, add `api.creneaulibre.ca`. Railway will give you a `CNAME` target.

### Service C — Frontend (`creneaulibre.ca`)
1. Click **+ Create** → **GitHub Repo** → select `arpan-nath/creneaulibre`.
2. Open **Settings** → **Source** → set **Root Directory** to `frontend`.
   - Railway automatically picks up `frontend/railway.json` (`Dockerfile` build + `/` healthcheck).
3. Open **Variables** and add:

```env
NEXT_PUBLIC_API_URL=https://api.creneaulibre.ca/api
```

> Note: `NEXT_PUBLIC_API_URL` is baked into the Next.js bundle at Docker build time. If you change it later, trigger a **Redeploy**.

4. In **Settings** → **Networking** → **Custom Domain**, add `creneaulibre.ca` (and optionally `www.creneaulibre.ca`). Railway will give you a `CNAME` target.

---

## 3. Configure DNS Records in Cloudflare

In Cloudflare → `creneaulibre.ca` → **DNS** → **Records**, add the two `CNAME` records Railway provided:

| Type | Name | Target | Proxy status |
|------|------|--------|--------------|
| `CNAME` | `@` | `<frontend-target>.up.railway.app` | DNS only (grey cloud) during SSL issuance, then Proxied optional |
| `CNAME` | `api` | `<backend-target>.up.railway.app` | DNS only (grey cloud) during SSL issuance, then Proxied optional |

> If you enable Cloudflare Proxy (orange cloud) after SSL certificates are issued, set **SSL/TLS → Overview** to **Full (strict)**.

---

## 4. Connect Twilio, Resend & Stripe

1. **Twilio (SMS)**: Buy a Canadian SMS-capable number (`+1 514...` or `+1 438...`) and set `TWILIO_ACCOUNT_SID`, `TWILIO_AUTH_TOKEN`, `TWILIO_FROM_NUMBER` on the backend service.
   - In the Twilio Console, open the number (or its Messaging Service) and set "A message comes in" to **Webhook**, `https://api.creneaulibre.ca/api/webhooks/twilio/sms`, **HTTP POST**. Without it, the STOP replies are only learned from Twilio when it refuses the next message.
   - Recommended: enable **Advanced Opt-Out** on a Messaging Service and add `ARRET` to its French opt-out keywords, so that these patients also get a confirmation.
   - The webhook is refused with `403 INVALID_SIGNATURE` unless `TWILIO_AUTH_TOKEN` is the one of the account that owns the number, and `APP_API_PUBLIC_BASE_URL` (or `TWILIO_SMS_WEBHOOK_URL`) matches the configured URL exactly.
2. **Resend (Email)**: Add `creneaulibre.ca` in Resend → **Domains**, paste the DKIM/SPF DNS records into Cloudflare, verify the domain, and set `RESEND_API_KEY` + `RESEND_FROM_EMAIL`.
3. **Stripe (Subscriptions)**:
   - Create two recurring CAD monthly prices in Stripe: **Solo ($29 CAD/mo)** and **Clinic ($49 CAD/mo)**, and paste their `price_...` IDs into `STRIPE_PRICE_ID_SOLO` and `STRIPE_PRICE_ID_CLINIC`.
   - In Stripe → **Developers** → **Webhooks**, add endpoint `https://api.creneaulibre.ca/api/webhooks/stripe` listening to:
     - `checkout.session.completed`
     - `customer.subscription.updated`
     - `customer.subscription.deleted`
     - `invoice.payment_failed`
   - Paste the signing secret (`whsec_...`) into `STRIPE_WEBHOOK_SECRET`.

---

## 5. Post-Deploy Smoke Test

1. Visit `https://api.creneaulibre.ca/api/health` → expect `{"status":"ok"}`.
2. Visit `https://creneaulibre.ca/login`, register a clinic, reload `/dashboard` (verifies `HttpOnly; Secure; SameSite=Lax` cookie across `creneaulibre.ca` ↔ `api.creneaulibre.ca`).
3. Open your public waitlist link (`https://creneaulibre.ca/waitlist/<your-slug>`) on your phone, join with your own phone/email, cancel a test slot in `/dashboard`, and verify the SMS/email arrives and claims the slot cleanly.
4. Reply `STOP` to the SMS: the entry must show the SMS channel as unsubscribed in `/dashboard`. Reply `START` to undo it.
5. Open the unsubscribe link of the email and confirm: the entry must show the email channel as unsubscribed. Use a test address, since this cannot be undone from the application.

> After the migration `V8`, the patients that a clinic added earlier are **not notified** until the clinic confirms their consent in `/dashboard` (see `docs/decisions.md`). Warn the clinics before deploying.
