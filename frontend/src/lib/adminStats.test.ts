import { expect, it } from "vitest";
import { dictionaries } from "@/i18n/dictionaries";
import { axisMax, fillDailySessions, planLabel, statusLabel } from "./adminStats";
import { formatShortDate, formatShortDay } from "./datetime";

it("fills the 30 days that end on the day of the figures", () => {
  const days = fillDailySessions(
    [
      { date: "2026-12-30", sessions: 3 },
      { date: "2026-12-01", sessions: 2 },
      { date: "2026-12-15", sessions: 1 },
      // Too old for the chart.
      { date: "2026-11-30", sessions: 9 },
    ],
    "2026-12-30T15:00:00Z",
  );
  expect(days).toHaveLength(30);
  expect(days[0]).toEqual({ date: "2026-12-01", sessions: 2 });
  expect(days[1]).toEqual({ date: "2026-12-02", sessions: 0 });
  expect(days[14]).toEqual({ date: "2026-12-15", sessions: 1 });
  expect(days[29]).toEqual({ date: "2026-12-30", sessions: 3 });
  expect(days.reduce((sum, { sessions }) => sum + sessions, 0)).toBe(6);
});

it("ends on the day in Toronto, not in UTC", () => {
  const days = fillDailySessions([], "2026-12-31T03:00:00Z");
  expect(days.at(-1)).toEqual({ date: "2026-12-30", sessions: 0 });
});

it("skips and repeats no day when the clocks change", () => {
  const dates = fillDailySessions([], "2027-03-20T15:00:00Z").map(
    ({ date }) => date,
  );
  expect(dates[0]).toBe("2027-02-19");
  expect(new Set(dates).size).toBe(30);
});

it("has no days for an invalid date", () => {
  expect(fillDailySessions([], "nonsense")).toEqual([]);
});

it.each([
  [0, 2],
  [2, 2],
  [3, 4],
  [5, 10],
  [11, 20],
  [41, 100],
  [NaN, 2],
])("rounds the top of the axis for %s to %s", (highest, top) => {
  expect(axisMax(highest)).toBe(top);
});

it("names the plans and statuses, and shows unknown ones as they are", () => {
  const { billing } = dictionaries.fr;
  expect(planLabel("TRIAL", billing)).toBe("Essai");
  expect(planLabel("CLINIC", billing)).toBe("Clinique");
  expect(planLabel("GOLD", billing)).toBe("GOLD");
  expect(planLabel(null, billing)).toBeNull();
  expect(statusLabel("PAST_DUE", billing)).toBe("Paiement en retard");
  expect(statusLabel("CANCELED", dictionaries.en.billing)).toBe("Canceled");
  expect(statusLabel("PAUSED", billing)).toBe("PAUSED");
  expect(statusLabel(null, billing)).toBeNull();
});

it("formats short dates in Toronto", () => {
  expect(formatShortDate("2026-12-30T04:59:00Z", "fr")).toBe("29 déc. 2026");
  expect(formatShortDate("2026-12-30T05:00:00Z", "en")).toBe("Dec 30, 2026");
  expect(formatShortDay("2026-12-30", "fr")).toBe("30 déc.");
});
