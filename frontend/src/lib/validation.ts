export const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

/** Same rule as the API: no empty part in the domain, nor invisible character. */
const PATIENT_EMAIL_PATTERN =
  /^[^\s\p{Z}\p{C}@]+@[^\s\p{Z}\p{C}@.]+(?:\.[^\s\p{Z}\p{C}@.]+)+$/u;

const PATIENT_EMAIL_MAX_LENGTH = 255;

/**
 * Whether the API accepts this trimmed email for a patient. It measures the
 * length in lower case. Like normalizePhone, follows ContactNormalizer.java.
 */
export function isPatientEmail(value: string): boolean {
  return (
    value.toLowerCase().length <= PATIENT_EMAIL_MAX_LENGTH &&
    PATIENT_EMAIL_PATTERN.test(value)
  );
}

/** Spaces and dashes of any kind, dots and parentheses, as in the API. */
const PHONE_SEPARATORS = /[\s\p{Z}\p{Pd}.()]+/gu;

/** Minimum length accepted by the API for a new password. */
export const MIN_PASSWORD_LENGTH = 8;

/**
 * Normalise un téléphone au format international du contrat (+15145550199).
 * Sans indicatif, le numéro est lu comme nord-américain. null si invalide.
 *
 * In a North American number, neither the area code nor the next three digits
 * start with 0 or 1. The international pattern leaves +1 out, so that a number
 * refused by this rule is not accepted there.
 */
export function normalizePhone(value: string): string | null {
  const compact = value.replace(PHONE_SEPARATORS, "");
  const northAmerican = /^(?:\+?1)?([2-9]\d{2}[2-9]\d{6})$/.exec(compact);
  if (northAmerican) return `+1${northAmerican[1]}`;
  return /^\+[2-9]\d{7,14}$/.test(compact) ? compact : null;
}

/** Absolute http(s) URL, or null: a redirect must never run another scheme. */
export function toHttpUrl(value: unknown): string | null {
  if (typeof value !== "string") return null;
  try {
    const url = new URL(value.trim());
    return /^https?:$/.test(url.protocol) ? url.href : null;
  } catch {
    return null;
  }
}
