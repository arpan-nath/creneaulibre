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
const COMPACT_DATE: Intl.DateTimeFormatOptions = {
  weekday: "short",
  day: "numeric",
  month: "short",
  year: "numeric",
};
const SHORT_DAY: Intl.DateTimeFormatOptions = {
  day: "numeric",
  month: "short",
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
  // En fr-CA, afficher le fuseau ajoute un zéro à l'heure (« 09 h 30 HNE », mais
  // « 9 h 30 » sans fuseau) : on le retire pour garder un seul format.
  return new Intl.DateTimeFormat(LOCALES[lang], {
    ...options,
    timeZone: TIME_ZONE,
  })
    .formatToParts(date)
    .map(({ type, value }) =>
      type === "hour" ? value.replace(/^0(?=\d)/, "") : value,
    )
    .join("")
    // formatToParts garde en anglais une espace fine que format() normalise.
    .replace(/\u202f/g, " ")
    // Keeps a French time ("9 h 30") on one line.
    .replace(/(\d)\s?h\s?(\d{2})/g, "$1\u00a0h\u00a0$2");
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

/** Day without the year, ex. "mardi 29 décembre" or "Tuesday, December 29". */
export function formatDay(iso: IsoDateString, lang: Lang): string {
  return format(iso, lang, { ...DATE, year: undefined });
}

/** Date for a table, ex. "30 déc. 2026" or "Dec 30, 2026". */
export function formatShortDate(iso: IsoDateString, lang: Lang): string {
  return format(iso, lang, { ...SHORT_DAY, year: "numeric" });
}

/** Time without its zone, ex. "8 h 30" or "8:30 a.m.". */
export function formatTime(iso: IsoDateString, lang: Lang): string {
  return format(iso, lang, { ...TIME, timeZoneName: undefined });
}

/** Time with its zone, ex. "9 h 30 HNE" or "9:30 a.m. EST". */
export function formatZonedTime(iso: IsoDateString, lang: Lang): string {
  return format(iso, lang, TIME);
}

/** Date abrégée et heures, ex. « ven. 15 janv. 2027, 9 h 30 – 10 h 00 HNE ». */
export function formatCompactRange(
  startIso: IsoDateString,
  endIso: IsoDateString,
  lang: Lang,
): string {
  const day = (iso: IsoDateString) => format(iso, lang, COMPACT_DATE);
  if (day(startIso) === day(endIso)) {
    return `${day(startIso)}, ${formatTimeRange(startIso, endIso, lang)}`;
  }
  const start = format(startIso, lang, { ...TIME, timeZoneName: undefined });
  return `${day(startIso)}, ${start} – ${day(endIso)}, ${format(endIso, lang, TIME)}`;
}

/**
 * Time left, ex. "1 h 05 min", "14 min 32 s" or "45 s", written the same way in
 * both languages. Non-breaking spaces keep it on one line.
 */
export function formatDuration(totalSeconds: number): string {
  const hours = Math.floor(totalSeconds / 3600);
  const minutes = Math.floor((totalSeconds % 3600) / 60);
  const seconds = totalSeconds % 60;
  const pad = (value: number) => String(value).padStart(2, "0");
  if (hours > 0) return `${hours}\u00a0h\u00a0${pad(minutes)}\u00a0min`;
  if (minutes > 0) return `${minutes}\u00a0min\u00a0${pad(seconds)}\u00a0s`;
  return `${seconds}\u00a0s`;
}

/**
 * Time since an instant, in whole minutes, hours or days, ex. "il y a 2 minutes"
 * or "2 minutes ago". Null under a minute, or if the clocks disagree.
 */
export function formatTimeAgo(
  iso: IsoDateString,
  now: number,
  lang: Lang,
): string | null {
  const then = Date.parse(iso);
  if (Number.isNaN(then)) return iso;
  const minutes = Math.floor((now - then) / 60_000);
  if (minutes < 1) return null;
  const ago = new Intl.RelativeTimeFormat(LOCALES[lang]);
  if (minutes < 60) return ago.format(-minutes, "minute");
  const hours = Math.floor(minutes / 60);
  if (hours < 24) return ago.format(-hours, "hour");
  return ago.format(-Math.floor(hours / 24), "day");
}

/**
 * Length of an appointment, ex. "45 min", "1 h" or "1 h 30 min", written the
 * same way in both languages. Null when the dates give no sensible length.
 */
export function formatAppointmentLength(
  startIso: IsoDateString,
  endIso: IsoDateString,
): string | null {
  const total = Math.round((Date.parse(endIso) - Date.parse(startIso)) / 60_000);
  if (!(total > 0 && total < 24 * 60)) return null;
  const hours = Math.floor(total / 60);
  const minutes = total % 60;
  return [
    hours > 0 && `${hours}\u00a0h`,
    minutes > 0 && `${minutes}\u00a0min`,
  ]
    .filter(Boolean)
    .join("\u00a0");
}

/** Short weekday of a calendar day, ex. "mar." or "Tue". */
export function formatWeekday(day: string, lang: Lang): string {
  return format(midday(day), lang, { weekday: "short" });
}

/** Calendar day for the axis of a chart, ex. "30 déc." or "Dec 30". */
export function formatShortDay(day: string, lang: Lang): string {
  return format(midday(day), lang, SHORT_DAY);
}

/** Calendar day in full, with its year only if asked: "Mardi 29 décembre". */
export function formatCalendarDay(
  day: string,
  lang: Lang,
  withYear = false,
): string {
  const text = (withYear ? formatDate : formatDay)(midday(day), lang);
  return text.charAt(0).toUpperCase() + text.slice(1);
}

/** Ex. "28 déc. – 3 janv. 2027", from the Monday of the week. */
export function formatWeek(monday: string, lang: Lang): string {
  const start = format(midday(monday), lang, SHORT_DAY);
  const end = format(midday(addDays(monday, 6)), lang, {
    ...SHORT_DAY,
    year: "numeric",
  });
  return `${start} – ${end}`;
}

const WALL_CLOCK = new Intl.DateTimeFormat("en-US", {
  timeZone: TIME_ZONE,
  hourCycle: "h23",
  year: "numeric",
  month: "numeric",
  day: "numeric",
  hour: "numeric",
  minute: "numeric",
  second: "numeric",
});

/** Décalage de Toronto (heure locale − UTC), en ms, à un instant donné. */
function torontoOffset(instant: number): number {
  const parts: Partial<Record<Intl.DateTimeFormatPartTypes, number>> = {};
  for (const { type, value } of WALL_CLOCK.formatToParts(instant)) {
    parts[type] = Number(value);
  }
  const { year = 0, month = 1, day, hour, minute, second } = parts;
  return Date.UTC(year, month - 1, day, hour, minute, second) - instant;
}

export type LocalTimeError = "invalid" | "nonexistent" | "ambiguous";

const DAY_MS = 24 * 60 * 60 * 1000;

/**
 * Convertit la valeur d'un champ datetime-local ("2027-01-15T09:30"), lue comme
 * heure de Toronto, en ISO-8601 UTC. Au printemps une heure n'existe pas ; à
 * l'automne une heure se répète et désigne deux instants : on refuse les deux.
 */
export function torontoLocalToUtc(
  value: string,
): { iso: IsoDateString } | { error: LocalTimeError } {
  const local = /^[1-9]\d{3}-\d{2}-\d{2}T\d{2}:\d{2}/.exec(value)?.[0];
  // L'heure locale est d'abord lue comme si elle était en UTC.
  const wall = local ? Date.parse(`${local}:00Z`) : NaN;
  // La relecture écarte une date hors calendrier, comme le 31 février.
  if (
    Number.isNaN(wall) ||
    new Date(wall).toISOString().slice(0, 16) !== local
  ) {
    return { error: "invalid" };
  }

  // Décalages en vigueur de part et d'autre d'un éventuel changement d'heure.
  const offsets = new Set([
    torontoOffset(wall - DAY_MS),
    torontoOffset(wall + DAY_MS),
  ]);
  const instants = [...offsets]
    .map((offset) => wall - offset)
    .filter((instant) => instant + torontoOffset(instant) === wall);

  if (instants.length === 0) return { error: "nonexistent" };
  if (instants.length > 1) return { error: "ambiguous" };
  return { iso: new Date(instants[0]).toISOString().replace(".000Z", "Z") };
}

/**
 * First instant of a day in Toronto, from the value of a date field
 * ("2026-12-26"). null if the date is blank, partial or invalid.
 */
export function torontoDayStartUtc(date: string): IsoDateString | null {
  const start = torontoLocalToUtc(`${date}T00:00`);
  return "iso" in start ? new Date(start.iso).toISOString() : null;
}

/**
 * Last millisecond of that day. It is read from the start of the next day,
 * because a day lasts 23 or 25 hours when the clocks change.
 */
export function torontoDayEndUtc(date: string): IsoDateString | null {
  if (!torontoDayStartUtc(date)) return null;
  const nextDay = new Date(Date.parse(`${date}T00:00:00Z`) + DAY_MS);
  const end = torontoDayStartUtc(nextDay.toISOString().slice(0, 10));
  return end && new Date(Date.parse(end) - 1).toISOString();
}

/** An instant that falls on this calendar day in Toronto, all year round. */
function midday(day: string): IsoDateString {
  return `${day}T17:00:00Z`;
}

/**
 * Wall clock in Toronto, as the value of a datetime-local field
 * ("2026-12-29T09:30"). Blank for an invalid date.
 */
export function toTorontoLocal(instant: IsoDateString | number): string {
  const time = typeof instant === "number" ? instant : Date.parse(instant);
  if (Number.isNaN(time)) return "";
  return new Date(time + torontoOffset(time)).toISOString().slice(0, 16);
}

/** Calendar day in Toronto ("2026-12-29"). Blank for an invalid date. */
export function toTorontoDay(instant: IsoDateString | number): string {
  return toTorontoLocal(instant).slice(0, 10);
}

/** Moves a calendar day, whatever the clock changes in between. */
export function addDays(day: string, count: number): string {
  return new Date(Date.parse(`${day}T00:00:00Z`) + count * DAY_MS)
    .toISOString()
    .slice(0, 10);
}

/** Monday of the week of this calendar day. */
export function startOfWeek(day: string): string {
  const weekday = new Date(`${day}T00:00:00Z`).getUTCDay();
  return addDays(day, -((weekday + 6) % 7));
}

/**
 * Adds real minutes to the value of a datetime-local field, read as Toronto
 * time. Blank when that value is not a valid time.
 */
export function addMinutesToLocal(value: string, minutes: number): string {
  const start = torontoLocalToUtc(value);
  if (!("iso" in start)) return "";
  return toTorontoLocal(Date.parse(start.iso) + minutes * 60_000);
}
