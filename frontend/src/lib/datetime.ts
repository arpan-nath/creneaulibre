import type { Lang } from "@/i18n/dictionaries";
import type { IsoDateString } from "@/types/api";

const TIME_ZONE = "America/Toronto";
const LOCALES: Record<Lang, string> = { fr: "fr-CA", en: "en-CA" };

const DATE: Intl.DateTimeFormatOptions = {
  weekday: "long",
  day: "numeric",
  month: "long",
  year: "numeric",
};
const TIME: Intl.DateTimeFormatOptions = {
  hour: "numeric",
  minute: "2-digit",
  timeZoneName: "short",
};

function format(
  iso: IsoDateString,
  lang: Lang,
  options: Intl.DateTimeFormatOptions,
): string {
  const date = new Date(iso);
  // Intl lève une exception sur une date invalide : on affiche alors le brut.
  if (Number.isNaN(date.getTime())) return iso;
  return new Intl.DateTimeFormat(LOCALES[lang], {
    ...options,
    timeZone: TIME_ZONE,
  }).format(date);
}

export function formatDate(iso: IsoDateString, lang: Lang): string {
  return format(iso, lang, DATE);
}

export function formatDateTime(iso: IsoDateString, lang: Lang): string {
  return format(iso, lang, { ...DATE, ...TIME });
}

export function formatTimeRange(
  startIso: IsoDateString,
  endIso: IsoDateString,
  lang: Lang,
): string {
  const start = format(startIso, lang, { ...TIME, timeZoneName: undefined });
  return `${start} – ${format(endIso, lang, TIME)}`;
}
