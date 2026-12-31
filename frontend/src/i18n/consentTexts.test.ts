import { existsSync, readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { CONSENT_TEXT_VERSION } from "./consentTexts";
import { dictionaries } from "./dictionaries";

const VERSION = "2026-12-31.v1";

/** Approved texts, by name of the constant in ConsentTexts.java. */
const APPROVED = {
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

// The file comes with the backend part: there is nothing to compare before.
describe.runIf(existsSync(BACKEND_FILE))("ConsentTexts.java", () => {
  it("has the same version and texts", () => {
    expect(javaStrings(readFileSync(BACKEND_FILE, "utf8"))).toMatchObject({
      CURRENT_VERSION: VERSION,
      ...APPROVED,
    });
  });
});
