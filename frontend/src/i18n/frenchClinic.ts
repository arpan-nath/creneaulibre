/** First words with a mute h: French elides before these.
 * Every other word starting with h is treated as aspirated (no elision).
 * Matching ignores case and accents and applies only to the whole first word.
 */
export const MUTE_H_FIRST_WORDS: readonly string[] = [
  "Hôtel",
  "Harmonie",
  "Hygiène",
  "Herboristerie",
  "Homéopathie",
  "Horizon",
  "Héritage",
  "Huile",
  "Humain",
  "Hôpital",
  "Hélène",
];

function normalize(value: string): string {
  return value
    .normalize("NFD")
    .replace(/[\u0300-\u036f]/g, "")
    .toLowerCase();
}

const MUTE_H = new Set(MUTE_H_FIRST_WORDS.map(normalize));
// Y is treated like a consonant for elision.
const VOWEL = /^[aeiouàâäéèêëîïôöùûü]/i;

function capitalizeLike(original: string, value: string): string {
  const first = original.charAt(0);
  return first !== first.toLowerCase()
    ? value.charAt(0).toUpperCase() + value.slice(1)
    : value;
}

/** French grammar for a business name following "de" or "que". */
export function insertFrenchClinic(
  template: string,
  preposition: string,
  separator: string,
  clinicName: string,
): string {
  const name = clinicName.trim();
  if (!name) return preposition + separator + clinicName;

  if (preposition.toLowerCase() === "de") {
    const le = /^le\s+(\S[\s\S]*)$/i.exec(name);
    if (le) return capitalizeLike(preposition, "du") + " " + le[1];
    const les = /^les\s+(\S[\s\S]*)$/i.exec(name);
    if (les) return capitalizeLike(preposition, "des") + " " + les[1];
  }

  const firstWord = /^[\p{L}\p{M}]+/u.exec(name)?.[0] ?? "";
  const elide =
    VOWEL.test(name.normalize("NFC")) || MUTE_H.has(normalize(firstWord));
  if (!elide) return preposition + separator + name;

  const apostrophe = /['’]/.exec(template)?.[0] ?? "'";
  const shortened = preposition.toLowerCase() === "de" ? "d" : "qu";
  return capitalizeLike(preposition, shortened) + apostrophe + name;
}

/** Replaces {clinic} placeholders with French grammar; leaves other ones to the caller. */
export function replaceWithFrenchClinic(
  template: string,
  values: Record<string, string | number>,
  french: boolean,
): string {
  if (!french || typeof values.clinic !== "string") {
    return template.replace(/\{(\w+)\}/g, (_, key: string) =>
      String(values[key] ?? ""),
    );
  }
  const clinic = values.clinic;
  return template.replace(
    /(^|[^\p{L}\p{N}_])(de|que)(\s+)\{clinic\}|\{(\w+)\}/giu,
    (
      _,
      boundary: string | undefined,
      preposition: string | undefined,
      separator: string | undefined,
      key: string | undefined,
    ) => {
      if (preposition !== undefined && separator !== undefined) {
        return (
          (boundary ?? "") +
          insertFrenchClinic(template, preposition, separator, clinic)
        );
      }
      if (key === "clinic") return clinic.trim() || clinic;
      return String(values[key ?? ""] ?? "");
    },
  );
}
