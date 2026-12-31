export const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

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
  const compact = value.replace(/[\s().-]/g, "");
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
