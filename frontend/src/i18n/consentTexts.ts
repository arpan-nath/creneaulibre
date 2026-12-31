/**
 * Version of the approved texts about consent. It must match
 * ConsentTexts.CURRENT_VERSION in the backend, which records it with each
 * consent: it is never sent by the frontend.
 *
 * Changing dashboard.attestSms, dashboard.attestEmail, unsubscribe.doneTitle, or
 * publicWaitlist.consentSms and consentEmail, which only exist here, requires a
 * new version on both sides.
 */
export const CONSENT_TEXT_VERSION = "2026-12-31.v1";
