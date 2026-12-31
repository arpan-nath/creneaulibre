import { existsSync, readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { CONSENT_TEXT_VERSION } from "./consentTexts";
import { dictionaries } from "./dictionaries";

const VERSION = "2026-12-31.v1";

/** Approved texts, by name of the constant in ConsentTexts.java. */
const APPROVED = {
  PUBLIC_WAITLIST_CONSENT_SMS_FR:
    "J'accepte de recevoir des alertes de {clinic} par SMS quand un créneau se libère. Je peux me désinscrire à tout moment en répondant STOP.",
  PUBLIC_WAITLIST_CONSENT_SMS_EN:
    "I agree to receive alerts from {clinic} by text message (SMS) when a slot opens up. I can unsubscribe at any time by replying STOP.",
  PUBLIC_WAITLIST_CONSENT_EMAIL_FR:
    "J'accepte de recevoir des alertes de {clinic} par courriel quand un créneau se libère. Chaque courriel contient un lien de désinscription.",
  PUBLIC_WAITLIST_CONSENT_EMAIL_EN:
    "I agree to receive alerts from {clinic} by email when a slot opens up. Each email contains an unsubscribe link.",
  CLINIC_ATTESTATION_SMS_FR:
    "Je confirme que ce patient a accepté de recevoir des messages de {clinic} par SMS au sujet des places libérées.",
  CLINIC_ATTESTATION_SMS_EN:
    "I confirm that this patient agreed to receive messages from {clinic} by text message (SMS) about freed-up slots.",
  CLINIC_ATTESTATION_EMAIL_FR:
    "Je confirme que ce patient a accepté de recevoir des messages de {clinic} par courriel au sujet des places libérées.",
  CLINIC_ATTESTATION_EMAIL_EN:
    "I confirm that this patient agreed to receive messages from {clinic} by email about freed-up slots.",
  EMAIL_UNSUBSCRIBED_FR: "Vous êtes désinscrit des courriels de {clinic}.",
  EMAIL_UNSUBSCRIBED_EN: "You are unsubscribed from emails from {clinic}.",
};

it("displays the approved texts, word for word", () => {
  const { fr, en } = dictionaries;
  expect(CONSENT_TEXT_VERSION).toBe(VERSION);
  expect({
    PUBLIC_WAITLIST_CONSENT_SMS_FR: fr.publicWaitlist.consentSms,
    PUBLIC_WAITLIST_CONSENT_SMS_EN: en.publicWaitlist.consentSms,
    PUBLIC_WAITLIST_CONSENT_EMAIL_FR: fr.publicWaitlist.consentEmail,
    PUBLIC_WAITLIST_CONSENT_EMAIL_EN: en.publicWaitlist.consentEmail,
    CLINIC_ATTESTATION_SMS_FR: fr.dashboard.attestSms,
    CLINIC_ATTESTATION_SMS_EN: en.dashboard.attestSms,
    CLINIC_ATTESTATION_EMAIL_FR: fr.dashboard.attestEmail,
    CLINIC_ATTESTATION_EMAIL_EN: en.dashboard.attestEmail,
    EMAIL_UNSUBSCRIBED_FR: fr.unsubscribe.doneTitle,
    EMAIL_UNSUBSCRIBED_EN: en.unsubscribe.doneTitle,
  }).toEqual(APPROVED);
});

const BACKEND_FILE = resolve(
  import.meta.dirname,
  "../../../backend/src/main/java/com/creneaulibre/backend/domain/ConsentTexts.java",
);

/** String constants, with their concatenated literals put back together. */
function javaStrings(source: string): Record<string, string> {
  const constants =
    /\bString\s+(\w+)\s*=\s*("(?:[^"\\]|\\.)*"(?:\s*\+\s*"(?:[^"\\]|\\.)*")*)\s*;/g;
  return Object.fromEntries(
    [...source.matchAll(constants)].map(([, name, value]) => [
      name,
      // These literals have the escapes of JSON.
      (value.match(/"(?:[^"\\]|\\.)*"/g) ?? [])
        .map((literal) => JSON.parse(literal) as string)
        .join(""),
    ]),
  );
}

// The file comes with PR #17, which merges before this change.
describe("ConsentTexts.java", () => {
  it("has the same version and texts", () => {
    expect(
      existsSync(BACKEND_FILE),
      "backend ConsentTexts.java not found — merge PR #17 first",
    ).toBe(true);
    expect(javaStrings(readFileSync(BACKEND_FILE, "utf8"))).toMatchObject({
      CURRENT_VERSION: VERSION,
      ...APPROVED,
    });
  });
});
