import type { Dictionary } from "@/i18n/dictionaries";
import type { AdminClinicStats, AdminDailySessions } from "@/types/api";
import { addDays, toTorontoDay } from "./datetime";

const CHART_DAYS = 30;

/**
 * The 30 calendar days that end on the day of `generatedAt` in Toronto, oldest
 * first, with 0 for the days the API left out. Empty if that date is invalid.
 */
export function fillDailySessions(
  daily: readonly AdminDailySessions[],
  generatedAt: string,
): AdminDailySessions[] {
  const lastDay = toTorontoDay(generatedAt);
  if (!lastDay) return [];
  const sessions = new Map(daily.map((day) => [day.date, day.sessions]));
  return Array.from({ length: CHART_DAYS }, (_, index) => {
    const date = addDays(lastDay, index - CHART_DAYS + 1);
    return { date, sessions: sessions.get(date) ?? 0 };
  });
}

/** Top of the axis: a round number whose half is a whole number too. */
export function axisMax(highest: number): number {
  for (let scale = 1; ; scale *= 10) {
    for (const step of [2, 4, 10]) {
      // Also ends the search on a value that is not a number.
      if (!(highest > step * scale)) return step * scale;
    }
  }
}

type BillingTexts = Dictionary["billing"];

/** An unknown value is shown as is, a missing one as null. */
export function planLabel(
  plan: AdminClinicStats["plan"],
  b: BillingTexts,
): string | null {
  switch (plan) {
    case "TRIAL":
      return b.planTrial;
    case "SOLO":
      return b.planSolo;
    case "CLINIC":
      return b.planClinic;
    default:
      return plan || null;
  }
}

export function statusLabel(
  status: AdminClinicStats["subscriptionStatus"],
  b: BillingTexts,
): string | null {
  switch (status) {
    case "TRIALING":
      return b.statusTrialing;
    case "ACTIVE":
      return b.statusActive;
    case "PAST_DUE":
      return b.statusPastDue;
    case "CANCELED":
      return b.statusCanceled;
    default:
      return status || null;
  }
}
