# Technical Decisions — CréneauLibre

Newest first. Each entry says what was decided and why.

## 2026-12-31 — Email unsubscribe per clinic, SMS `STOP` for all the clinics
- **SMS**: all the clinics send from the same Twilio number. A `STOP` is addressed to that number and says nothing about a clinic, and Twilio blocks the number itself. It therefore applies to all the clinics, as does the error `21610`.
- **Email**: each email names one clinic, and its link carries the token of an entry of that clinic. `POST /api/public/unsubscribe/{token}` only unsubscribes the patient from that clinic, for its current and future entries. A patient who leaves one clinic keeps the alerts of the others.
- Each entry that changes gets an audit log without personal data nor actor, in its own clinic: `WAITLIST_SMS_OPTED_OUT`, `WAITLIST_SMS_OPTED_IN`, `WAITLIST_SMS_CARRIER_OPT_OUT_21610` or `WAITLIST_EMAIL_UNSUBSCRIBED`.

## 2026-12-31 — An SMS opt-out is not revealed to another clinic
- Showing `OPTED_OUT` on an entry that a clinic has just added would tell it that the patient is known to another clinic. The new entry therefore shows a neutral `OK`, and the attestation is accepted.
- `ConsentGatedNotificationSender` still checks the phone number in all the clinics right before each message: after a `STOP`, no SMS is sent.
- Consequence: the offer is created and the patient counts in `cancel-preview`, although they receive no SMS. Leaving them out would reveal the opt-out. A blocked message is only logged on the server.
- Limit: a `STOP` received while entries exist in several clinics is written on all of them, and each of these clinics sees it, without its origin.

## 2026-12-31 — `OptOutType` and more keywords for Twilio
- With [Advanced Opt-Out](https://www.twilio.com/docs/messaging/tutorials/advanced-opt-out), Twilio adds `OptOutType` (`STOP`, `START` or `HELP`) to the webhook when it recognizes a keyword. It prevails over the text, so that customized keywords work and the application agrees with Twilio. `HELP` changes nothing.
- Without it, the text is compared with our own list, which now includes `REVOKE` and `OPTOUT` (opt-out keywords of Twilio) and `YES` (opt-in).
- Limit: on toll-free numbers, Twilio does not lift its own block for `YES`, only for `START` and `UNSTOP`. The next message then fails with `21610`, which records the opt-out again.

## 2026-12-31 — SMS in GSM-7, texts in sync with the frontend
- The guillemets `« »` around the name of the service were removed from the SMS. They are not in GSM 03.38, and a single such character switches the whole message to UCS-2: 70 characters per segment instead of 160, hence a higher cost. The emails keep them.
- `Gsm7Test` checks the character table and the STOP notices; `NativeProvidersTest` checks the whole message with it. Names typed by a clinic are sent as is: a `ç` or an `ê` in one of them still switches the message to UCS-2.
- `ConsentTexts` now holds all the messages sent to patients and the wording of the public form. `ConsentTextsSyncTest` compares the consent texts with `frontend/src/i18n/dictionaries.ts` and fails if they differ, since the stored version must refer to what the patient really read.

## 2026-12-31 — Unsubscribe requests limited by token
- `POST /api/public/unsubscribe/{token}` allows 20 requests per minute per token instead of per IP address. With the one-click of RFC 8058, mail providers send the requests of many patients from a few shared addresses, and a limit per address would lose legitimate ones.
- The key is the SHA-256 of the token, so that the limiter keeps no secret and no long value in memory.
- Consequence: trying many different tokens is not limited here. They are unguessable.

## 2026-12-31 — One normalization and `400 INVALID_CONTACT`
- `ContactNormalizer` is the only path for the contacts of patients: creation by the clinic, attestation, public form, comparison with the opt-outs, and sending. A contact that it cannot normalize could not be compared with the opt-outs, so it is refused with `400 INVALID_CONTACT`, and never used for sending if it is already stored.
- North American numbers follow the NANP with or without `1` or `+1`: 10 digits, area code and exchange starting with 2 to 9. Before, any `+1` number of a valid E.164 length was accepted. The other countries need `+` and 8 to 15 digits.
- A missing contact remains a `VALIDATION_ERROR`; only a contact that is present but invalid is an `INVALID_CONTACT`.

## 2026-12-31 — Backfill of the consent per channel (migration `V8`)
- **Entries of the public form** (`consent_given_at` set) keep their consent, for the channels that the patient chose and whose contact is present: `consent_source = PATIENT_FORM`, `consent_text_version = v1-legacy`. These patients agreed to the wording that preceded the versioned texts, so they are not given the current version, `2026-12-31.v1`.
- **Entries added by a clinic** (`consent_given_at` null) have no proof of consent. They become `NO_CONSENT` and are **no longer notified** until the clinic attests the consent (`POST .../waitlist/{entryId}/consent`). Under CASL, the sender must be able to prove the consent.
- **Unsubscribe tokens** of existing rows must be unguessable. On MySQL, `UUID()` is derived from the time, and `REPLACE(UUID(), '-', '')` can give the same value to all the rows of an `UPDATE`. The migration therefore uses `RANDOM_BYTES(32)` on MySQL, in a version comment that H2 ignores; H2 uses `UUID()`, which is random there. New tokens come from `RandomTokens`.
- `consent_given_at` is kept, as the date of the first consent whatever the channel.
- `consent_source`, `consent_text_version` and `consent_recorded_by_user_id` describe the **last** consent recorded, except that an attestation by the clinic never replaces `PATIENT_FORM`, which is a better proof: the source, the text version and the existing dates are kept, and only a channel without consent gets a date. The audit log keeps each attestation and its author.

## 2026-12-31 — One consent gate right before the providers
- `ConsentGatedNotificationSender` is the only user of the providers (Twilio, Resend, webhook, log). It reads the consent again for each message, since the patient may opt out while the message is queued. When it cannot check, it does not send.
- `OfferEligibility` applies the same rules earlier, so that patients who cannot be reached keep their turn. The only exception is an SMS opt-out known from another clinic, which must not be revealed (see above).
- An opt-out is about a phone number or an email, not an entry: it applies whatever the spelling, including to entries created later, in all the clinics for SMS and in one clinic for emails (see above). Neither a clinic nor the public form can cancel it, since anyone can type the contact of somebody else.
- Consequence: only a `START` reply cancels an SMS opt-out, and **nothing in the application cancels an email one**. For a patient who changes their mind, it takes a manual change in the database.
- The opt-outs are stored on the waitlist entries. Deleting all the entries of a contact, for example with a clinic, also deletes its opt-out. Twilio keeps its own list for SMS.

## 2026-12-31 — SMS opt-out with Twilio
- The inbound webhook answers with an empty TwiML, `<Response></Response>`: Twilio already sends the confirmation, and advises against sending another one. See [Advanced Opt-Out](https://www.twilio.com/docs/messaging/tutorials/advanced-opt-out).
- `ARRET` is not one of the default keywords of Twilio. The application honours it, but the patient only gets a confirmation if the keyword is added to Advanced Opt-Out, in French.
- [Error 21610](https://www.twilio.com/docs/api/errors/21610) (unsubscribed recipient) records the opt-out, in case the webhook was missed. Only the direct response of the API is read. Twilio documents that this error can also be reported asynchronously, on the status of the message; that would need a status callback, which is not implemented.
- The webhook is authenticated by its [signature](https://www.twilio.com/docs/usage/webhooks/webhooks-security), compared in constant time. Without `TWILIO_AUTH_TOKEN`, everything is refused.

## 2026-12-31 — Unsubscribing from emails
- Each email contains a link to a page of the frontend, and the `List-Unsubscribe` and `List-Unsubscribe-Post` headers of [RFC 8058](https://www.rfc-editor.org/rfc/rfc8058), which let mail software unsubscribe in one click by calling the API directly.
- `GET /api/public/unsubscribe/{token}` is read-only, because mail software and antivirus programs open links by themselves. Only the `POST` unsubscribes. It is idempotent and ignores its body.

## 2026-12-31 — Versioned texts
- `ConsentTexts` holds the texts about consent, in French and in English, with a version stored with each consent. The frontend displays its own copy, which `ConsentTextsSyncTest` compares with them: any change to these texts must be made on both sides, and must also change `ConsentTexts.CURRENT_VERSION`.
