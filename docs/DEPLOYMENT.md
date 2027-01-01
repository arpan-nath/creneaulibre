# Production Deployment Guide — CréneauLibre (`creneaulibre.ca`)

This guide deploys **CréneauLibre** (MySQL 9.7.4, image mysql:9 on Railway, + Spring Boot API + Next.js frontend) on **Railway** and connects your custom domain (`creneaulibre.ca` + `api.creneaulibre.ca`) through **Cloudflare DNS**.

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

### Service A — MySQL 9.7.4 (image mysql:9 on Railway)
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
# Required with the prod profile: an https:// URL of the API; the application refuses to start otherwise.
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
# Optional: email to each of ADMIN_EMAILS when messages could not be delivered, at most one per window and per instance
# of the backend (off by default). Also when a STOP or an
# unsubscription could not be recorded (STOP_NOT_RECORDED, UNSUBSCRIBE_NOT_RECORDED), or not applied yet
# (OPT_OUT_NOT_APPLIED: it already blocks the messages, and is tried again).
# OPS_ALERT_EMAIL_ENABLED=true
# ADMIN_EMAILS also gives access to the usage statistics: see the README before adding an address.
# ADMIN_EMAILS=<admin@...>
# OPS_ALERT_WINDOW=15m
# Retries: the defaults are justified in docs/decisions.md. NOTIFICATION_RETRY_ENABLED=false stops them, and the alerts.
# NOTIFICATION_CONNECT_TIMEOUT (2s) and NOTIFICATION_READ_TIMEOUT (5s) must stay below 15s together: the application
# refuses to start otherwise.
# Opt-outs: recorded at once, then applied to the waitlists by a task. Keep the defaults. This task has no switch
# on purpose: without it, the opt-outs would pile up, with their phone numbers and emails.
# OPT_OUT_INBOX_POLL_INTERVAL=1s, OPT_OUT_INBOX_CLAIM_LEASE=30s, OPT_OUT_INBOX_RETENTION=24h, OPT_OUT_INBOX_PURGE_INTERVAL=1h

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

---

## 6. Migration `V8`: Consent and Opt-Out

Planned merge order: **#16** (judgment skills and CI guards), then **#17** (consent and opt-out, migration `V8`), then **#15** (consent frontend).

This procedure requires Arpan's approval. Nothing in it is executed by the pull request itself.

1. **Rehearsal on a MySQL 8 copy with fictitious data.** Create a disposable MySQL 8.0 database, apply `V1`–`V7`, and add fictitious entries: public self-signups with `consent_given_at`, clinic-added entries without consent, `EMAIL`/`SMS`/`BOTH` channels, and earlier offers. Apply `V8__consent_and_opt_out.sql` with Flyway. Check that every entry has a unique, non-null `unsubscribe_token`; public entries kept their consent (`PATIENT_FORM`, `v1-legacy`); clinic-added entries have no consent until attested; `sms_dispatches` contains the earlier SMS offers of real clinics only.
2. **Backup and notice to clinics.** Take a full MySQL snapshot or backup of production. Tell the clinics that patients they added earlier without recorded consent will not be notified until they attest that consent.
3. **Deployment without overlapping instances.** Confirm that the production `APP_API_PUBLIC_BASE_URL` is an `https://` URL, because the new version refuses to start otherwise. Stop all old backend instances before starting the new one, so that no old instance runs during or after the migration: an old instance would write entries without the new consent data. Then start the new backend, which runs `V8` at startup.
4. **Verification.** Check that `flyway_schema_history` has version `8` with `success = 1`, that `GET /api/health` returns `200`, and that the logs show no startup error. Run `SELECT COUNT(*) FROM waitlist_entries WHERE unsubscribe_token IS NULL;` (expected: `0`) and compare `SELECT COUNT(*), COUNT(DISTINCT unsubscribe_token) FROM waitlist_entries;` (both values must be equal). Check the waitlist statuses with fictitious or internal data, without sending real messages unless approved. Configure the Twilio inbound webhook only after approval.
5. **Rollback.** MySQL DDL cannot be rolled back as a whole; do not drop columns while the service is running. Stop the new backend. If the service was not yet reopened and no new data was written, restore the snapshot from step 2 and deploy the previous backend. If new data was written, first save the current database: restoring the snapshot loses every change since then, including opt-outs, which must be reapplied before any message is sent. Prefer fixing forward in that case.

---

## 7. Migration `V9`: Notification Outbox, Contact Locks and Opt-Out Inbox

`V9` only adds three tables: `notification_outbox` and `inbound_opt_outs`, both empty, and `contact_send_locks`, with 4096 rows that hold nothing but a number. No existing row changes, and no earlier offer is sent again. This procedure requires Arpan's approval. Nothing in it is executed by the pull request itself.

1. **Rehearsal from `V8` to `V9` on a MySQL 9.7.4 copy with fictitious data.** Production runs MySQL 9.7.4 (image mysql:9 on Railway). Create a disposable MySQL 9.7.4 database, apply `V1`–`V8` with Flyway (`target=8`), and add fictitious data: a real clinic and a demo, entries, slots, `PENDING` and `EXPIRED` offers, and a row in `sms_dispatches`. Note `CHECKSUM TABLE` for each table, then apply `V9__notification_outbox.sql` with Flyway. Check that:
   - the checksums are the same, and `notification_outbox` and `inbound_opt_outs` are empty;
   - a second row for the same `offer_id` and `channel` is refused (error `1062`);
   - deleting a clinic deletes its rows in `notification_outbox`, and `DELETE FROM clinics` leaves no offer behind;
   - `contact_send_locks` has a single column, `stripe INT`, its primary key, and no foreign key (`SHOW CREATE TABLE contact_send_locks`);
   - `SELECT COUNT(*), MIN(stripe), MAX(stripe) FROM contact_send_locks;` gives `4096`, `0` and `4095`;
   - after a message and a `STOP` with fictitious data, that query gives the same result: nothing is ever written to this table;
   - `inbound_opt_outs` has no foreign key (`SHOW CREATE TABLE inbound_opt_outs`). After a `STOP` with fictitious data, its row is gone within a few seconds, and the entry shows the opt-out.

   `V9` changed while its pull request was open: a test database that already has an earlier `V9` is refused by Flyway (checksum). Drop that disposable database, and never use `flyway repair` on production for it.
2. **Backup.** Take a full MySQL snapshot or backup of production.
3. **Deployment.** The new backend runs `V9` at startup. An old instance that still runs ignores the three tables. **During the overlap of a rolling deployment, the guarantees are therefore incomplete:**
   - a `STOP` or an unsubscription received by the new instance waits in `inbound_opt_outs` for about a second, and the old instance does not read that table: it can still send a message meanwhile. Once the opt-out is applied to the entries, both respect it;
   - a `STOP` received by the old instance is written to the entries directly, without waiting for a message that the new one is sending: that message can still leave just after it;
   - the messages of the old instance are attempted once, without any retry nor alert, and are lost if it stops first;
   - all the guarantees hold once the old instance has stopped. To have no such window, stop all the old instances before starting the new one, as for `V8`, at the price of a short interruption. Otherwise, deploy when no clinic is cancelling slots, and keep the overlap short.

   Each instance uses 20 connections at most (18 + 2), so 40 with two new instances: check that `max_connections` allows it (151 by default).
4. **Verification.** Check that `flyway_schema_history` has version `9` with `success = 1`, that `SELECT COUNT(*), MIN(stripe), MAX(stripe) FROM contact_send_locks;` gives `4096`, `0` and `4095`, and that `GET /api/health` returns `200`. Never empty `contact_send_locks`, and restore it with its rows: without them, no message leaves and no `STOP` is applied. `SELECT type, COUNT(*), MIN(received_at) FROM inbound_opt_outs WHERE processed_at IS NULL GROUP BY type;` must be empty, or only hold the last seconds: never select `contact_key`, which is a phone number or an email. Later, `SELECT status, last_error_code, COUNT(*) FROM notification_outbox GROUP BY status, last_error_code;` shows the deliveries without any patient data. Search the logs for `NOTIFICATION_DELIVERY_FAILED`, for `OPT_OUT_NOT_APPLIED` (an opt-out that blocks the messages but that the clinic does not see; it is tried again by itself) and for `STOP_NOT_RECORDED`: the latter is a `STOP` that must be recorded by hand, from the messages received at that time in the Twilio console.
5. **Rollback.** First stop the traffic and wait until no row of `inbound_opt_outs` has `processed_at` at `NULL` (query above, a few seconds): the previous version does not read this table, and would send messages to these patients. Then deploy the previous backend and keep the tables: the previous version starts with them. The messages still `PENDING` are not sent meanwhile. If the new version is deployed again, those whose offer has expired are cancelled, not sent.

> **Deleting a clinic by hand**: delete its offers, slots and waitlist entries first, in the order of `DemoClinicCleanupService`. Production is MySQL 9.7.4. `V9` no longer adds a cascading foreign key from `notification_outbox` to `slot_offers`, which made `DELETE FROM clinics` leave offers behind on 9.7.4 (see `docs/decisions.md`).
