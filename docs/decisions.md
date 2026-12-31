# Technical Decisions — CréneauLibre

Newest first. Each entry says what was decided and why.

## 2026-12-31 — Backfill of the consent per channel (migration `V8`)
- **Entries of the public form** (`consent_given_at` set) keep their consent, for the channels that the patient chose and whose contact is present: `consent_source = PATIENT_FORM`, `consent_text_version = v1-legacy`. These patients agreed to the wording that preceded the versioned texts, so they are not given the current version, `2026-12-31.v1`.
- **Entries added by a clinic** (`consent_given_at` null) have no proof of consent. They become `NO_CONSENT` and are **no longer notified** until the clinic attests the consent (`POST .../waitlist/{entryId}/consent`). Under CASL, the sender must be able to prove the consent.
- **Unsubscribe tokens** of existing rows must be unguessable. On MySQL, `UUID()` is derived from the time, and `REPLACE(UUID(), '-', '')` can give the same value to all the rows of an `UPDATE`. The migration therefore uses `RANDOM_BYTES(32)` on MySQL, in a version comment that H2 ignores; H2 uses `UUID()`, which is random there. New tokens come from `RandomTokens`.
- `consent_given_at` is kept, as the date of the first consent whatever the channel.
- `consent_source`, `consent_text_version` and `consent_recorded_by_user_id` describe the **last** consent recorded. When a clinic attests a second channel, they replace those of the public form; the audit log keeps each attestation.

## 2026-12-31 — One consent gate right before the providers
- `ConsentGatedNotificationSender` is the only user of the providers (Twilio, Resend, webhook, log). It reads the consent again for each message, since the patient may opt out while the message is queued. When it cannot check, it does not send.
- `OfferEligibility` applies the same rules earlier, so that patients who cannot be reached keep their turn, and `cancel-preview` stays exact.
- An opt-out is about a phone number or an email, not an entry: it applies to all the clinics, whatever the spelling, including to entries created later. Neither a clinic nor the public form can cancel it, since anyone can type the contact of somebody else.
- Consequence: only a `START` reply cancels an SMS opt-out, and **nothing in the application cancels an email one**. For a patient who changes their mind, it takes a manual change in the database.
- The opt-outs are stored on the waitlist entries. Deleting all the entries of a contact, for example with a clinic, also deletes its opt-out. Twilio keeps its own list for SMS.

## 2026-12-31 — SMS opt-out with Twilio
- The inbound webhook answers with an empty TwiML, `<Response></Response>`: Twilio already sends the confirmation, and advises against sending another one. See [Advanced Opt-Out](https://www.twilio.com/docs/messaging/tutorials/advanced-opt-out).
- `ARRET` is not one of the default keywords of Twilio. The application honours it, but the patient only gets a confirmation if the keyword is added to Advanced Opt-Out, in French.
- Twilio also blocks the number by default for `REVOKE` and `OPTOUT`, which the webhook does not recognize: no SMS is delivered, but the entry still shows the channel as allowed until an error `21610` is received.
- [Error 21610](https://www.twilio.com/docs/api/errors/21610) (unsubscribed recipient) records the opt-out, in case the webhook was missed. Only the direct response of the API is read. Twilio documents that this error can also be reported asynchronously, on the status of the message; that would need a status callback, which is not implemented.
- The webhook is authenticated by its [signature](https://www.twilio.com/docs/usage/webhooks/webhooks-security), compared in constant time. Without `TWILIO_AUTH_TOKEN`, everything is refused.

## 2026-12-31 — Unsubscribing from emails
- Each email contains a link to a page of the frontend, and the `List-Unsubscribe` and `List-Unsubscribe-Post` headers of [RFC 8058](https://www.rfc-editor.org/rfc/rfc8058), which let mail software unsubscribe in one click by calling the API directly.
- `GET /api/public/unsubscribe/{token}` is read-only, because mail software and antivirus programs open links by themselves. Only the `POST` unsubscribes. It is idempotent and ignores its body.

## 2026-12-31 — Versioned texts
- `ConsentTexts` holds the texts about consent, in French and in English, with a version stored with each consent. The frontend displays its own copy of the attestations, and the wording of the public form is only there: any change to these texts must also change `ConsentTexts.CURRENT_VERSION`.
