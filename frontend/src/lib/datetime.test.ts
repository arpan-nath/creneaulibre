import { expect, it } from "vitest";
import {
  addDays,
  addMinutesToLocal,
  formatCalendarDay,
  formatTimeAgo,
  formatWeek,
  formatWeekday,
  startOfWeek,
  toTorontoDay,
  toTorontoLocal,
} from "./datetime";

it.each([
  [-5, null, null],
  [59, null, null],
  [60, "il y a 1 minute", "1 minute ago"],
  [179, "il y a 2 minutes", "2 minutes ago"],
  [3_600, "il y a 1 heure", "1 hour ago"],
  [86_399, "il y a 23 heures", "23 hours ago"],
  [172_800, "il y a 2 jours", "2 days ago"],
])("tells how long ago an instant was (%i s)", (seconds, fr, en) => {
  const iso = "2026-12-29T15:00:00Z";
  const now = Date.parse(iso) + seconds * 1000;
  const plain = (text: string | null) => text?.replace(/\s/g, " ") ?? null;
  expect(plain(formatTimeAgo(iso, now, "fr"))).toBe(fr);
  expect(plain(formatTimeAgo(iso, now, "en"))).toBe(en);
});

it("does not fail on an instant that cannot be read", () => {
  expect(formatTimeAgo("nonsense", 0, "fr")).toBe("nonsense");
});

it("reads the day and the time in Toronto, not in UTC", () => {
  expect(toTorontoDay("2026-12-30T04:59:00Z")).toBe("2026-12-29");
  expect(toTorontoDay("2026-12-30T05:00:00Z")).toBe("2026-12-30");
  expect(toTorontoLocal("2026-07-01T13:30:00Z")).toBe("2026-07-01T09:30");
  expect(toTorontoDay("nonsense")).toBe("");
});

it.each([
  ["2026-12-28", "2026-12-28"],
  ["2026-12-31", "2026-12-28"],
  ["2027-01-03", "2026-12-28"],
  ["2027-01-04", "2027-01-04"],
])("starts the week of %s on Monday %s", (day, monday) => {
  expect(startOfWeek(day)).toBe(monday);
});

it("moves by calendar days across clock changes and years", () => {
  expect(addDays("2027-03-13", 1)).toBe("2027-03-14");
  expect(addDays("2027-03-14", 1)).toBe("2027-03-15");
  expect(addDays("2027-01-03", -7)).toBe("2026-12-27");
});

it("adds real minutes to a local time", () => {
  expect(addMinutesToLocal("2026-12-29T09:30", 45)).toBe("2026-12-29T10:15");
  expect(addMinutesToLocal("2026-12-31T23:30", 60)).toBe("2027-01-01T00:30");
  // Clocks go from 2:00 to 3:00 that night.
  expect(addMinutesToLocal("2027-03-14T01:30", 60)).toBe("2027-03-14T03:30");
  expect(addMinutesToLocal("", 60)).toBe("");
  expect(addMinutesToLocal("2027-03-14T02:30", 60)).toBe("");
});

it("formats calendar days without shifting them", () => {
  expect(formatCalendarDay("2026-12-29", "fr")).toBe("Mardi 29 décembre");
  expect(formatCalendarDay("2026-07-01", "en", true)).toBe(
    "Wednesday, July 1, 2026",
  );
  expect(formatWeekday("2026-12-29", "fr")).toBe("mar.");
  expect(formatWeek("2026-12-28", "fr")).toMatch(/^28 déc\. – 3 janv\. 2027$/);
});
