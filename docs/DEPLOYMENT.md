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
CONTACT_HASH_KEY=<your-base64-key-of-at-least-32-bytes>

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
# unsubscription could not be recorded (STOP_NOT_RECORDED, UNSUBSCRIBE_NOT_RECORDED, CARRIER_OPT_OUT_NOT_RECORDED), or not
# applied yet (OPT_OUT_NOT_APPLIED, OPT_OUT_DELAYED: it already blocks the messages, and is tried again; see section 7).
# OPS_ALERT_EMAIL_ENABLED=true
# ADMIN_EMAILS also gives access to the usage statistics: see the README before adding an address.
# ADMIN_EMAILS=<admin@...>
# OPS_ALERT_WINDOW=15m
# Retries: the defaults are justified in docs/decisions.md. NOTIFICATION_RETRY_ENABLED=false stops them, and the alerts.
# NOTIFICATION_CONNECT_TIMEOUT (2s) and NOTIFICATION_READ_TIMEOUT (5s) must stay below 15s together: the application
# refuses to start otherwise.
# Opt-outs: recorded at once, then applied to the waitlists by a task. Keep the defaults. This task has no switch
# on purpose: without it, the opt-outs would pile up, with their phone numbers and emails.
# OPT_OUT_INBOX_POLL_INTERVAL=1s, OPT_OUT_INBOX_CLAIM_LEASE=30s, OPT_OUT_INBOX_RETENTION=24h, OPT_OUT_INBOX_PURGE_INTERVAL=1h,
# OPT_OUT_INBOX_ALERT_AFTER=5m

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

### Healthcheck timeout and watch paths

On 2027-01-02 the backend deployment `e395233d` (commit `3877d62`, a frontend-only PR) failed the Railway healthcheck by about 1 second. Spring was ready after 60.2 s of process time, while `healthcheckTimeout` was 60. `backend/railway.json` now sets `healthcheckTimeout` to 180. Flyway stayed under 1 s; the slowdown was JVM start, Hibernate and bean initialization. Resources were not saturated.

Measured on 2027-01-02 (Eastern Time), Spring duration / process duration:

| Deploy | Time | Spring | Process |
| --- | --- | --- | --- |
| `611547ba` | 00:31 | 14.2 s | 15.7 s |
| #26 | 09:30 | 18.3 s | 19.5 s |
| #29 | 09:51 | 42.3 s | 49.0 s |
| #32 (`e395233d`) | 10:18 | 47.9 s | 60.2 s, failed |

Watch paths keep a frontend-only commit from redeploying the backend, and a backend-only commit from redeploying the frontend. Patterns are relative to the repository root, even with Root Directory `backend` or `frontend` ([build configuration](https://docs.railway.com/builds/build-configuration), [monorepo](https://docs.railway.com/deployments/monorepo)):

- Backend: `/backend/**` (includes `backend/railway.json`)
- Frontend: `/frontend/**` (includes `frontend/railway.json`)

A PR that touches both `backend/` and `frontend/` redeploys both services.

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
   - **Delivery status callbacks** (`POST /api/webhooks/twilio/status`): `StatusCallback` is set **per message** on each outbound Twilio SMS (`${APP_API_PUBLIC_BASE_URL}/api/webhooks/twilio/status`), so **no Twilio Console change is needed**. The callback URL carries the connection overrides `#rc=3&rp=ct,rt,5xx`, so that Twilio retries a callback that failed. It is only sent when `APP_API_PUBLIC_BASE_URL` is a public `https://` address. A reconciliation job reads from Twilio the status of the SMS still without a final status. Applying migration `V10` (`db/migration/V10__delivery_status.java`) in production requires Arpan's explicit green light. If it fails in the middle, run `flyway repair`, then start again: its steps are idempotent.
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

`V9` adds three tables: `notification_outbox` and `inbound_opt_outs`, both empty, and `contact_send_locks`, with 4096 rows that hold nothing but a number. It also adds two empty columns to `waitlist_entries`, `sms_last_opt_out_at` and `sms_last_opt_out_id`. No existing value changes, and no earlier offer is sent again. This procedure requires Arpan's approval. Nothing in it is executed by the pull request itself.

1. **Rehearsal from `V8` to `V9` on a MySQL 9.7.4 copy with fictitious data.** Production runs MySQL 9.7.4 (image mysql:9 on Railway). Create a disposable MySQL 9.7.4 database, apply `V1`–`V8` with Flyway (`target=8`), and add fictitious data: a real clinic and a demo, entries, slots, `PENDING` and `EXPIRED` offers, and a row in `sms_dispatches`. Note `CHECKSUM TABLE` for each table, and for `waitlist_entries`, whose checksum changes with its new columns, the result of `SELECT COUNT(*), SUM(CRC32(CONCAT_WS('|', id, clinic_id, service_id, status, IFNULL(sms_consent_at, '-'), IFNULL(email_consent_at, '-'), IFNULL(sms_opted_out_at, '-'), IFNULL(email_unsubscribed_at, '-'), sms_opt_out_hidden, unsubscribe_token))) FROM waitlist_entries;`. Then apply `V9__notification_outbox.sql` with Flyway. Check that:
   - the checksums (except that of `waitlist_entries`) and the result above are the same, `sms_last_opt_out_at` and `sms_last_opt_out_id` are `NULL` everywhere, and `notification_outbox` and `inbound_opt_outs` are empty;
   - a second row for the same `offer_id` and `channel` is refused (error `1062`);
   - deleting a clinic deletes its rows in `notification_outbox`, and `DELETE FROM clinics` leaves no offer behind;
   - `contact_send_locks` has a single column, `stripe INT`, its primary key, and no foreign key (`SHOW CREATE TABLE contact_send_locks`);
   - `SELECT COUNT(*), MIN(stripe), MAX(stripe) FROM contact_send_locks;` gives `4096`, `0` and `4095`;
   - after a message and a `STOP` with fictitious data, that query gives the same result: nothing is ever written to this table;
   - `inbound_opt_outs` has no foreign key (`SHOW CREATE TABLE inbound_opt_outs`). After a `STOP` with fictitious data, its row is gone within a few seconds, and the entry shows the opt-out.

   `V9` changed while its pull request was open: a test database that already has an earlier `V9` is refused by Flyway (checksum). Drop that disposable database, and never use `flyway repair` on production for it.
2. **Backup.** Take a full MySQL snapshot or backup of production.
3. **Deployment.** The new backend runs `V9` at startup. An old instance that still runs ignores the three tables and the two columns. **During the overlap of a rolling deployment, the guarantees are therefore incomplete:**
   - a `STOP` or an unsubscription received by the new instance waits in `inbound_opt_outs` for about a second, and the old instance does not read that table: it can still send a message meanwhile. Once the opt-out is applied to the entries, both respect it;
   - a `STOP` received by the old instance is written to the entries directly, without waiting for a message that the new one is sending: that message can still leave just after it;
   - the messages of the old instance are attempted once, without any retry nor alert, and are lost if it stops first;
   - all the guarantees hold once the old instance has stopped. To have no such window, stop all the old instances before starting the new one, as for `V8`, at the price of a short interruption. Otherwise, deploy when no clinic is cancelling slots, and keep the overlap short.

   Each instance uses 20 connections at most (18 + 2), so 40 with two new instances: check that `max_connections` allows it (151 by default).
4. **Verification.** Check that `flyway_schema_history` has version `9` with `success = 1`, that `SELECT COUNT(*), MIN(stripe), MAX(stripe) FROM contact_send_locks;` gives `4096`, `0` and `4095`, and that `GET /api/health` returns `200`. Never empty `contact_send_locks`, and restore it with its rows: without them, no message leaves and no `STOP` is applied. `SELECT type, COUNT(*), MIN(received_at) FROM inbound_opt_outs WHERE processed_at IS NULL GROUP BY type;` must be empty, or only hold the last seconds: never select `contact_key`, which is a phone number or an email. Later, `SELECT status, last_error_code, COUNT(*) FROM notification_outbox GROUP BY status, last_error_code;` shows the deliveries without any patient data. Search the logs for `NOTIFICATION_DELIVERY_FAILED`, for `OPT_OUT_NOT_APPLIED` and the ERROR `OPT_OUT_DELAYED` (opt-outs that block the messages but that the clinics do not see; they are tried again by themselves) and for `STOP_NOT_RECORDED`: the latter is a `STOP` that must be recorded by hand, from the messages received at that time in the Twilio console.
5. **Rollback.** Follow "Rollback from `V9`" below. Never only stop the new version: the previous one does not read `inbound_opt_outs`, and would send messages to the patients whose opt-out is still there.

### Rollback from `V9`

The worker that applies the opt-outs is a task of the backend, without a switch (see "Keep the defaults" in section 2). So the backend has to **keep running, without any public traffic, until the inbox is empty**, and only then be replaced.

**Every write in production needs Arpan's approval, one by one**: the `INSERT` and `UPDATE` below, and the changes in Railway, Cloudflare or Twilio. The `SELECT` queries also read production data, and need it too. Prefer fixing forward: a rollback loses the unsubscriptions by email that are attempted while the traffic is cut, and delays the `STOP` replies.

There is no flag that refuses the sendings, on purpose: it would not stop the `STOP` replies from arriving, which is what fills the inbox. (The **previous** version, which does not read the inbox, does run with its sendings disabled for a while: step 7.) The messages that the new version still sends meanwhile (retries, follow-up waves) are safe: it checks the inbox right before each one.

**Prepare the acceptance check of step 8 before step 1**, while the dashboard still works: a waitlist entry with Arpan's own number, with his agreement, in an internal test clinic, with the SMS consent and not opted out.

**The inbox query**, used at each step. Never select `contact_key`, which is a phone number or an email:

```sql
SELECT type, COUNT(*) AS waiting, MIN(id) AS oldest_id, MIN(received_at) AS oldest
FROM inbound_opt_outs WHERE processed_at IS NULL GROUP BY type;
```

1. **Cut the public traffic only.** Note the time in UTC: it is `T0`. Do not stop, redeploy nor change a variable of the backend: a variable is only applied by a new deployment.
   - If `api.creneaulibre.ca` is proxied by Cloudflare (orange cloud) and the backend has no other public domain, block the host with a custom rule in Cloudflare. It is the simplest to undo.
   - Otherwise, in Railway, remove the custom domain of the backend and any generated `*.up.railway.app` domain (**Settings** → **Networking**), after noting its target and port. Railway applies the networking changes immediately, without a deployment ([staged changes](https://docs.railway.com/deployments/staged-changes)). Its documentation does not say that the service keeps running: check it in the next point. Adding the domain again can give another `CNAME` target and `TXT` record to copy to Cloudflare.
   - Check that `https://api.creneaulibre.ca/api/health` no longer answers from outside, **and** that the same deployment is still active in Railway, with no new start in its logs.
   - From now on, the frontend shows errors, and Twilio cannot deliver the replies (error [11200](https://www.twilio.com/docs/api/errors/11200)). It only retries a connection that it could not open, once, and never later ([connection overrides](https://www.twilio.com/docs/usage/webhooks/webhooks-connection-overrides)). Step 3 finds these replies.
2. **Drain the inbox.** Run the query until it returns nothing, twice, 10 seconds apart. It normally takes a few seconds. If a row stays for more than a minute, search the logs for `OPT_OUT_NOT_APPLIED` and `OPT_OUT_DELAYED`, then see "A row that is never applied" below.
3. **Recover the `STOP` replies received since `T0` minus 10 minutes**, from Twilio, read-only. This margin of 10 minutes covers the clocks and a cut that began a little before the time noted. A duplicate is harmless: the same opt-out applied twice leaves the patient opted out (it is idempotent).
   - **Console**: Monitor → Logs → Messaging, from `T0` minus 10 minutes to now, direction incoming ([messaging logs](https://www.twilio.com/docs/messaging/features/messaging-logs)). The list can be exported to CSV: it holds phone numbers and texts, so delete the file afterwards, and never commit nor send it.
   - **Or the API**, with a `GET`, which changes nothing ([Message resource](https://www.twilio.com/docs/messaging/api/message-resource), [message history](https://www.twilio.com/docs/messaging/tutorials/how-to-retrieve-and-modify-message-history)). `To` is our number, so only the incoming messages are returned. No parameter filters the body: `jq` does it here. `DateSent` is a day, in GMT: start from the day of `T0` minus 10 minutes (the previous day, if that is before midnight), then compare `date_sent` with `T0` minus 10 minutes.

     ```bash
     curl -sG "https://api.twilio.com/2010-04-01/Accounts/$TWILIO_ACCOUNT_SID/Messages.json" \
       -u "$TWILIO_ACCOUNT_SID:$TWILIO_AUTH_TOKEN" \
       --data-urlencode "To=$TWILIO_FROM_NUMBER" --data-urlencode "DateSent>=2027-01-31" --data-urlencode "PageSize=1000" \
     | jq -r '(.next_page_uri // "last page" | "# next: " + .),
         (.messages[] | select(.direction == "inbound")
           | (.body | ascii_upcase | gsub("^\\s+|\\s+$"; "")) as $word
           | select($word | test("^(STOP|ARR[EÊê]T|UNSUBSCRIBE|END|QUIT|CANCEL|STOPALL|REVOKE|OPTOUT|START|UNSTOP|YES)$"))
           | [.date_sent, .from, $word] | @tsv)'
     ```

     If there is a next page, call `https://api.twilio.com` followed by that path as well.
   - The keywords are those of `TwilioWebhookService` (`OPT_OUT` and `OPT_IN`). The message does not say what Advanced Opt-Out understood: **add the keywords customized in Twilio**, if any, and read the other replies, for example "stop please".
   - For each number, only the last keyword counts. If it is an opt-in, do nothing: at worst the patient replies `START` again. If it is an opt-out, add it to the inbox **while the new version still runs**: it applies it, with the right clinic and the audit log. Number in E.164, `date_sent` in UTC. Repeating it is harmless: a duplicate is safe, since the opt-out is idempotent.

     ```sql
     -- A write: needs Arpan's approval.
     INSERT INTO inbound_opt_outs (type, contact_key, received_at) VALUES ('STOP', '+1514XXXXXXX', '2027-01-31 15:04:05');
     ```
   - Then drain the inbox again (step 2).
   - **Unsubscriptions by email** cannot be recovered: the page showed an error to the patient, and nothing keeps the request. Keep the interruption short.
4. **Stop the new version**: in Railway, **Remove** its deployment ([deployment actions](https://docs.railway.com/deployments/deployment-actions)). Wait until it has stopped.
5. **Check the inbox again, now that nothing runs.** A message sent at the last moment may have added a `CARRIER_21610`.
   - Nothing: go on.
   - Any row: **do not start the previous version.** Deploy the new one again, still without any public domain, and go back to step 2. If it cannot start, apply each row by hand (below).
6. **List the replies once more** (step 3), for those received since the last list. Nothing runs any more: apply them by hand, with "An opt-out without a row" below.
7. **Deploy the previous version, still without traffic and with its sendings disabled.** **Needs Arpan's approval**, for the variables and for the deployment. Keep the tables and columns of `V9`: this version ignores them, and starts with them. Deploy its commit, rather than with the **Rollback** of Railway, which restores the variables of the old deployment.

   **Set the variables BEFORE the deployment**: they must be there from the first start, since this version sends as soon as it runs, and does not read the inbox. Note the current values, set those below, and save them without deploying: hold **Alt** while clicking **Deploy** ([staged changes](https://docs.railway.com/deployments/staged-changes)). A plain **Deploy** would redeploy the service at once. Check that they are saved, and only then deploy the commit:

   ```env
   # No message can leave: .invalid never exists (RFC 2606), so every call to a provider fails.
   TWILIO_BASE_URL=https://sending-disabled.invalid
   RESEND_BASE_URL=https://sending-disabled.invalid
   # No follow-up wave.
   EXPIRATION_ENABLED=false
   # The browsers of the clinics are refused (403): nobody can cancel a slot.
   CORS_ALLOWED_ORIGINS=https://closed.invalid
   # For step 10: the instance that stops keeps answering Twilio while the next one starts.
   RAILWAY_DEPLOYMENT_OVERLAP_SECONDS=60
   RAILWAY_DEPLOYMENT_DRAINING_SECONDS=30
   ```

   - Keep `TWILIO_ACCOUNT_SID`, `TWILIO_AUTH_TOKEN` and `TWILIO_FROM_NUMBER`: the token checks the signature of the replies, and without it every `STOP` would be refused. If `NOTIFICATION_WEBHOOK_URL` is set, give it the same `.invalid` address.
   - This version tries a message once: one that fails here is lost, hence the last two locks. Check in the variables of the **active** deployment that all of them are there, before going on. If one is missing, **Remove** the deployment, and start this step again.
   - **Until step 10, the unsubscribe page does not work**, like the rest of the frontend: its origin is refused (`403 CORS_REJECTED`), nothing is recorded, and the patient sees an error. **From step 8 on, the one-click link of the mail software works** (`List-Unsubscribe-Post`): its servers call the API directly with a `POST` without any `Origin`, which the CORS filter lets through, and this version applies it at once. A mail software that sends an `Origin` would be refused. Before step 8, neither works, since the network is closed. So keep these steps short: a patient refused here has to try again after step 10.
8. **Reopen the network, so that the webhook receives the replies again**: undo step 1. **Needs Arpan's approval.** The sendings are still disabled. Check `GET /api/health`, then that an unsigned request reaches the application: `curl -si -X POST https://api.creneaulibre.ca/api/webhooks/twilio/sms` must answer `403` with `INVALID_SIGNATURE` (a `403` of Cloudflare has no such code). Note the time in UTC: it is `T1`. From `T1` on, this version applies a `STOP` to the entries before it answers Twilio.
   - **This `403` only proves that the webhook can be reached**, neither that Twilio calls it, nor that its signature is accepted (`TWILIO_AUTH_TOKEN`, URL), nor that a `STOP` is applied.
   - **The real acceptance check: a test `STOP` from Arpan's own number, with his agreement**, and no other number. Use the entry prepared before step 1. In one SQL session, set `SET @key = '+1514XXXXXXX';` (his number), and run the `still_notifiable` query of "Apply it by hand" below: it must give `1` or more. Arpan sends `STOP` to our Twilio number from his phone. Within a minute, check that:
     - the same query gives `0`, without any `UPDATE` by hand;
     - the logs show `SMS opt-out received: N waitlist entries updated`, with the same `N`;
     - Monitor → Logs → Errors, in Twilio, shows no error for the webhook.

     Arpan then replies `START`, and the query must give the first number again. Twilio answers both with its own confirmation SMS. In step 9, the last keyword of his number is thus an opt-in: nothing to apply.
   - If the `STOP` is not applied, **do not go on**: the replies of the patients are not applied either. Find out why (signature, URL of the webhook in Twilio), fix it, take a new `T1`, and do this check again. If it cannot be done, nothing proves that a `STOP` is applied: tell Arpan, who decides whether to go on.
9. **Only now, list the replies from `T0` minus 10 minutes until now** (step 3), at least one minute after `T1`, and apply by hand the opt-outs found, with "An opt-out without a row" below. This list leaves no gap: what was received before `T1` is in it, and what comes after is received by the webhook.
   - For each number, only the last keyword counts, as in step 3.
   - In Twilio, Monitor → Logs → Errors must show no error for the webhook (`11200`, or any other) since `T1`. Otherwise, fix it, take a new `T1`, and list again.
   - `still_notifiable` must be `0` for each number. **Do not go on before that**: the previous version does not read `inbound_opt_outs`.
   - **Catch up once more, right before step 10**, once its approval is given and nothing else is left to do: list the replies from `T1` minus 10 minutes until now (step 3), and look at the errors of the webhook again. Time has passed since the list above, and a reply that the webhook missed meanwhile would only be found after the first messages. Apply any missing opt-out by hand, with `still_notifiable` at `0`. If one was missing, find out why before going on.
10. **Enable the sendings again. Needs Arpan's approval**: from here on, real patients receive messages. Only right after the last catch-up of step 9. Put back the values noted in step 7 for the first four variables, and for `NOTIFICATION_WEBHOOK_URL` if you changed it (remove `TWILIO_BASE_URL` and `RESEND_BASE_URL` if they were not set), in a single deployment. The network stays open, and the two instances overlap: both write a `STOP` to the entries directly, and both read them before each message. Check `GET /api/health` and a login, then go to step 11 without waiting.
11. **Catch up at once, as soon as the deployment of step 10 is active and the old instance has stopped** (after its overlap and draining, about 90 seconds). The last list of step 9 does not cover the build, the startup nor the change of instance, and real messages leave as soon as the new instance runs. So list the replies from `T1` minus 10 minutes until now (step 3), look for errors of the webhook in Twilio since `T1`, and apply any missing opt-out by hand, with `still_notifiable` at `0`. Nothing should be missing: an instance answered the webhook all along. What is left is the risk of any deployment: a reply that Twilio could not deliver meanwhile, whose patient could receive a message before this list.
12. **Clean up, without redeploying. Needs Arpan's approval**, since it changes variables in Railway. Remove the two `RAILWAY_DEPLOYMENT_*` variables, or put back the values noted in step 7 if they were set before. Railway only [stages this change](https://docs.railway.com/variables), and a plain **Deploy** would redeploy the service, with its sendings enabled: hold **Alt** while clicking **Deploy**, which saves it without a redeployment ([staged changes](https://docs.railway.com/deployments/staged-changes)). Check that no new deployment started. If one did, do step 11 again once its old instance has stopped.

The messages still `PENDING` in `notification_outbox` are not sent by the previous version. If the new one is deployed again, those whose offer has expired are not sent: they are reported as failures (`OFFER_EXPIRED`), or cancelled if they had become useless.

### A row that is never applied

Alert `OPT_OUT_DELAYED` or `OPT_OUT_NOT_APPLIED`. **The patient is protected meanwhile**: the row already blocks the messages of this version. So there is no hurry, unless a rollback is waiting. Look for the cause first: the row is tried again by itself, and is applied as soon as it can be.

**1. Look**, without showing the contact. Run everything in the same session, since the next steps use its variables, with the `mysql` client, which does not print what goes `INTO` a variable:

```sql
SELECT id, type, clinic_id, entry_id, received_at, claimed_until, contact_key IS NULL AS without_contact
FROM inbound_opt_outs WHERE processed_at IS NULL ORDER BY received_at, id LIMIT 20;

SET @id = 0; -- the id of the row, from the query above or from the logs
SET @type = NULL, @key = NULL, @clinic = NULL, @entry = NULL, @at = NULL, @right_type = NULL, @right_clinic = NULL;
SELECT type, contact_key, clinic_id, entry_id, received_at INTO @type, @key, @clinic, @entry, @at
FROM inbound_opt_outs WHERE id = @id AND processed_at IS NULL;
SELECT @type, @clinic, @entry, @at;

-- Must be 0: the requests of a contact are applied in order. Otherwise, start with the oldest one.
SELECT COUNT(*) AS earlier FROM inbound_opt_outs
WHERE contact_key = @key AND processed_at IS NULL AND (received_at < @at OR (received_at = @at AND id < @id));

-- Is something holding the lock of an entry? A transaction that lasts is a cause to fix, not the row.
SELECT trx_mysql_thread_id, trx_started, trx_rows_locked FROM information_schema.innodb_trx ORDER BY trx_started;

-- All the stripes must be there: see step 4 above.
SELECT COUNT(*) FROM contact_send_locks;
```

Also read the class of the exception after `OPT_OUT_NOT_APPLIED id=...` in the logs.

A row whose `type` is unknown (log: `OPT_OUT_NOT_APPLIED id=... unknown type`) stays as it is, not processed, for inspection. It is reported again at each end of the lease. The other contacts are applied; the later requests of the same contact wait behind it, and the messages to this contact are refused:

- a phone number: its SMS, in all the clinics, like a `STOP`, whatever `clinic_id` says;
- an email with a `clinic_id`: its emails from that clinic only;
- an email without a `clinic_id`: its emails from **all** the clinics, since nobody knows which one it is about.

Meanwhile, a patient of this email who uses the unsubscribe link is told that their request is recorded and that they will no longer receive emails from this clinic (`202 UNSUBSCRIBE_RECORDED_PENDING`), not that it is done. Their unsubscription is recorded behind the row, and is applied once the row is. **This is a promise made to the patient: never delete a pending `UNSUBSCRIBE` row that is not applied.** A patient who has not used the link yet still sees the form.

Inspect it first: find out which version wrote it, and what it means. Then choose, **only with Arpan's approval** for any write in production:

- **Correct its type, while the application runs**: it then applies the row by itself within a minute, with the audit log. Prefer this. Type `STOP` for a phone number, `UNSUBSCRIBE` for an email, which also needs its clinic.

  **For an email whose row has no clinic: one row per clinic.** The row protects the patient in all the clinics, but once corrected, it is only about one. If its clinic is known for certain, correct it. If nobody knows, first add a row for each of the other clinics that hold this email, with this `INSERT`, and only then correct this one. The new rows wait behind it, so the patient is protected all along. In the other order, the other clinics could write to the patient again.

  ```sql
  -- A write: needs Arpan's approval. ONLY if the row has no clinic and nobody knows which one. Same session as step 1.
  SELECT DISTINCT clinic_id FROM waitlist_entries WHERE id = @entry OR LOWER(TRIM(patient_email)) = @key;
  -- No clinic: stop here, and leave the row as it is (see below).
  SET @right_clinic = NULL;    -- replace NULL with any of them: the one for the row itself, kept for the UPDATE below
  INSERT INTO inbound_opt_outs (type, contact_key, clinic_id, received_at)
  SELECT DISTINCT 'UNSUBSCRIBE', @key, clinic_id, @at FROM waitlist_entries
  WHERE @clinic IS NULL AND @key LIKE '%@%' AND (id = @entry OR LOWER(TRIM(patient_email)) = @key) AND clinic_id <> @right_clinic;
  SELECT ROW_COUNT() AS added; -- Must be the number of clinics above, minus 1. Otherwise, stop.
  ```

  **If no clinic is found, neither correct nor close the row.** No entry holds this email, so there is nothing to apply it to: once corrected, it would be deleted without leaving any trace, and the patient could receive emails after joining a waitlist again. Left as it is, it blocks the emails of all the clinics, and the alert goes on. If the patient joins a clinic later, the query finds it: start again from step 1. If a rollback is waiting, tell Arpan, who decides: the previous version does not read this row.

  Otherwise, the row itself:

  ```sql
  -- A write: needs Arpan's approval. @id comes from step 1.
  SET @right_type = 'STOP';    -- or 'UNSUBSCRIBE'
  -- A STOP has no clinic: @right_clinic stays NULL, as step 1 left it. An UNSUBSCRIBE needs one: if it was chosen above,
  -- it is still there. Otherwise, set the clinic of the row, or the one known for certain:
  -- SET @right_clinic = 0;
  UPDATE inbound_opt_outs SET type = @right_type, clinic_id = @right_clinic
  WHERE id = @id AND processed_at IS NULL
    AND (@right_type = 'STOP' AND contact_key LIKE '+%' AND @right_clinic IS NULL
      OR @right_type = 'UNSUBSCRIBE' AND contact_key LIKE '%@%' AND @right_clinic IS NOT NULL);
  SELECT ROW_COUNT() AS corrected; -- Must be 1.
  ```

- **Or apply it by hand** (step 2), if the application does not run. **Set `@type` first, as written there**: it still holds the unknown value, with which the `UPDATE` statements change nothing.

**2. Apply it by hand**, only if the cause cannot be fixed. **These are writes in production: they need Arpan's explicit approval**, after a backup, and on the result of the queries above.

**First, set what to apply.** Step 1 copied the type of the row into `@type`. If it is unknown, each `UPDATE` below would change **nothing, without any error**. Same session as step 1:

```sql
-- Only for a row of an unknown type, once its meaning is known: run one of these two. It changes the variable, not the row.
-- SET @type = 'STOP';         -- a phone number
-- SET @type = 'UNSUBSCRIBE';  -- an email
-- Only for an email whose row has no clinic: the id of the clinic, or of each one in turn if nobody knows.
-- SET @clinic = 0;

-- Always. Must be 1. Otherwise, stop: nothing would be applied.
SELECT COALESCE(@type IN ('STOP', 'CARRIER_21610') AND @key LIKE '+%'
  OR @type = 'UNSUBSCRIBE' AND @clinic IS NOT NULL AND (@key LIKE '%@%' OR @key IS NULL AND @entry IS NOT NULL), 0) AS ready;
```

The clinics that hold an email, if its row has no clinic: `SELECT DISTINCT clinic_id FROM waitlist_entries WHERE id = @entry OR LOWER(TRIM(patient_email)) = @key;`. Apply the `UNSUBSCRIBE` in each of them before closing the row, since it protects them all. If there is none, do not close it (see above).

For a `STOP` or a `CARRIER_21610`, in all the clinics. The clinics see `UNAVAILABLE`, since SQL does not say which one the patient answered:

```sql
START TRANSACTION;
UPDATE waitlist_entries SET sms_last_opt_out_at = @at, sms_last_opt_out_id = @id
WHERE @type IN ('STOP', 'CARRIER_21610') AND sms_opted_out_at IS NOT NULL
  AND (sms_last_opt_out_at IS NULL OR sms_last_opt_out_at < @at)
  AND REGEXP_REPLACE(patient_phone, '[^0-9]', '') IN (SUBSTRING(@key, 2), SUBSTRING(@key, IF(@key LIKE '+1%', 3, 2)));
UPDATE waitlist_entries SET sms_opted_out_at = LEFT(@at, 19), sms_opt_out_hidden = TRUE,
  sms_last_opt_out_at = @at, sms_last_opt_out_id = @id
WHERE @type IN ('STOP', 'CARRIER_21610') AND sms_opted_out_at IS NULL
  AND REGEXP_REPLACE(patient_phone, '[^0-9]', '') IN (SUBSTRING(@key, 2), SUBSTRING(@key, IF(@key LIKE '+1%', 3, 2)));
-- Must be 0. Otherwise: ROLLBACK.
SELECT COUNT(*) AS still_notifiable FROM waitlist_entries WHERE sms_opted_out_at IS NULL
  AND REGEXP_REPLACE(patient_phone, '[^0-9]', '') IN (SUBSTRING(@key, 2), SUBSTRING(@key, IF(@key LIKE '+1%', 3, 2)));
COMMIT;
```

For an `UNSUBSCRIBE`, in its clinic only:

```sql
START TRANSACTION;
UPDATE waitlist_entries SET email_unsubscribed_at = LEFT(@at, 19)
WHERE @type = 'UNSUBSCRIBE' AND email_unsubscribed_at IS NULL AND clinic_id = @clinic
  AND (id = @entry OR LOWER(TRIM(patient_email)) = @key);
-- Must be 0. Otherwise: ROLLBACK.
SELECT COUNT(*) AS still_subscribed FROM waitlist_entries
WHERE email_unsubscribed_at IS NULL AND clinic_id = @clinic AND (id = @entry OR LOWER(TRIM(patient_email)) = @key);
COMMIT;
```

For a `START`, change no entry: the patient stays opted out, and can reply `START` again.

**3. Then, and only then, close the row**, in a separate transaction: as long as it is open, it blocks the messages. Do not delete it: the application does it 24 hours later (`OPT_OUT_INBOX_RETENTION`). The previous version does not: after a rollback, delete it by hand, with the same approval, since it holds a phone number or an email.

```sql
-- A write: needs Arpan's approval.
UPDATE inbound_opt_outs SET processed_at = UTC_TIMESTAMP(6) WHERE id = @id AND processed_at IS NULL;
```

These writes add nothing to the audit log of the clinics: note the ids, the time and the approval elsewhere, without the contact.

**An opt-out without a row** (a reply found in Twilio once the new version is stopped): same `UPDATE` as for a `STOP`, with these values instead of those of step 1, and nothing to close:

```sql
SET @id = NULL, @type = 'STOP', @key = '+1514XXXXXXX', @at = '2027-01-31 15:04:05'; -- date_sent, in UTC
```

> **Deleting a clinic by hand**: delete its offers, slots and waitlist entries first, in the order of `DemoClinicCleanupService`, and delete its `EMAIL` rows from `contact_suppressions` in the same transaction, keeping the global `SMS` suppressions. Production is MySQL 9.7.4. `V9` no longer adds a cascading foreign key from `notification_outbox` to `slot_offers`, which made `DELETE FROM clinics` leave offers behind on 9.7.4 (see `docs/decisions.md`).
