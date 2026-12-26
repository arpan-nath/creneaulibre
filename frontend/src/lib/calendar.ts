import type { IsoDateString } from "@/types/api";

/** UTC instant as YYYYMMDDTHHMMSSZ, or null if the date cannot be read. */
function toCalendarUtc(iso: IsoDateString): string | null {
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return null;
  return date.toISOString().replace(/[-:]|\.\d{3}/g, "");
}

/** Prefilled Google Calendar event, or null if its dates are not usable. */
export function googleCalendarUrl({
  title,
  details,
  startsAt,
  endsAt,
}: {
  title: string;
  details: string;
  startsAt: IsoDateString;
  endsAt: IsoDateString;
}): string | null {
  const start = toCalendarUtc(startsAt);
  const end = toCalendarUtc(endsAt);
  if (!start || !end || Date.parse(endsAt) <= Date.parse(startsAt)) return null;
  const query = new URLSearchParams({
    action: "TEMPLATE",
    text: title,
    dates: `${start}/${end}`,
    details,
  });
  return `https://calendar.google.com/calendar/render?${query}`;
}
