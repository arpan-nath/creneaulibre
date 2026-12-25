export const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

/**
 * Normalise un téléphone au format international du contrat (+15145550199).
 * Sans indicatif, le numéro est lu comme nord-américain. null si invalide.
 */
export function normalizePhone(value: string): string | null {
  const compact = value.replace(/[\s().-]/g, "");
  const northAmerican = /^(?:\+?1)?([2-9]\d{9})$/.exec(compact);
  if (northAmerican) return `+1${northAmerican[1]}`;
  return /^\+[2-9]\d{7,14}$/.test(compact) ? compact : null;
}
