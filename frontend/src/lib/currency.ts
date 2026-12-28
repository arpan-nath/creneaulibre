import type { Lang } from "@/i18n/dictionaries";

const LOCALES: Record<Lang, string> = { fr: "fr-CA", en: "en-CA" };

/**
 * CAD amount, ex. "85 $" or "85,50 $" in French, "$85" or "$85.50" in English.
 * The cents are only shown when there are some. A missing amount reads as 0.
 */
export function formatCadCents(
  cents: number | null | undefined,
  lang: Lang,
): string {
  const amount = Number.isFinite(cents) ? Number(cents) : 0;
  const digits = amount % 100 === 0 ? 0 : 2;
  return new Intl.NumberFormat(LOCALES[lang], {
    style: "currency",
    currency: "CAD",
    minimumFractionDigits: digits,
    maximumFractionDigits: digits,
  }).format(amount / 100);
}

/** Text to edit in a price field, read back by parsePriceToCents. */
export function centsToPriceInput(
  cents: number | null | undefined,
  lang: Lang,
): string {
  if (cents == null) return "";
  const text = (cents / 100).toFixed(cents % 100 === 0 ? 0 : 2);
  return lang === "fr" ? text.replace(".", ",") : text;
}

/**
 * Reads a price typed in dollars, with a dot or a comma before the cents.
 * Returns null if blank, and "invalid" for anything that is not an amount >= 0.
 */
export function parsePriceToCents(raw: string): number | null | "invalid" {
  if (!raw.trim()) return null;
  // Spaces can separate the thousands, and the sign may be typed or pasted.
  const match = /^(\d+)(?:[.,](\d{0,2}))?$/.exec(raw.replace(/[\s$]/g, ""));
  if (!match) return "invalid";
  // Whole numbers only: 1.15 * 100 is not exactly 115.
  const cents = Number(match[1]) * 100 + Number((match[2] ?? "").padEnd(2, "0"));
  return Number.isSafeInteger(cents) ? cents : "invalid";
}
