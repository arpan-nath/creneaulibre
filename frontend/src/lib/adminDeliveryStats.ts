import type { Lang } from "@/i18n/dictionaries";
import type {
  AdminClinicStats,
  AdminStatsResponse,
  AdminStatsWindow,
} from "@/types/api";

export function formatStatPercent(value: number | null, lang: Lang): string {
  if (value === null) return "—";
  return new Intl.NumberFormat(lang + "-CA", {
    style: "percent",
    maximumFractionDigits: 1,
  }).format(value / 100);
}

export function formatStatSeconds(value: number | null, lang: Lang): string {
  if (value === null) return "—";
  const seconds = new Intl.NumberFormat(lang + "-CA", {
    maximumFractionDigits: 1,
  }).format(value / 1000);
  return seconds + "\u00a0s";
}

export function formatStatCount(value: number | null, lang: Lang): string {
  return value === null ? "—" : value.toLocaleString(lang + "-CA");
}

type Fields = Record<string, unknown>;

function isObject(value: unknown): value is Fields {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

const isCount = (value: unknown): boolean =>
  typeof value === "number" && Number.isSafeInteger(value) && value >= 0;

const isPercent = (value: unknown): boolean =>
  value === null ||
  (typeof value === "number" &&
    Number.isFinite(value) &&
    value >= 0 &&
    value <= 100);

const isDuration = (value: unknown): boolean =>
  value === null ||
  (typeof value === "number" && Number.isFinite(value) && value >= 0);

const isDate = (value: unknown): boolean =>
  typeof value === "string" && Number.isFinite(Date.parse(value));

function all(value: Fields, keys: readonly string[], check: (v: unknown) => boolean) {
  return keys.every((key) => check(value[key]));
}

export const LEAD_TIME_BUCKETS = ["LT_2H", "H2_6", "H6_24", "GE_24H"] as const;

function isSmsLatency(value: unknown, window: AdminStatsWindow): boolean {
  return (
    isObject(value) &&
    value.window === window &&
    all(value, ["count", "unresolvedCount"], isCount) &&
    all(
      value,
      ["p50Ms", "p95Ms", "queueP50Ms", "queueP95Ms", "carrierP50Ms", "carrierP95Ms"],
      isDuration,
    ) &&
    all(value, ["under30sPct", "failedPct"], isPercent)
  );
}

function isFillRow(value: unknown): value is Fields {
  return (
    isObject(value) &&
    all(value, ["cancelled", "filled"], isCount) &&
    isPercent(value.fillRatePct)
  );
}

function isFillByCancellation(value: unknown, window: AdminStatsWindow): boolean {
  return (
    isObject(value) &&
    value.window === window &&
    all(value, ["totalCancelled", "filled", "unfilled", "eligibleCancelled"], isCount) &&
    all(value, ["fillRatePct", "fillRateGe2hPct", "fillRateGe2hEligiblePct"], isPercent) &&
    Array.isArray(value.byHour) &&
    value.byHour.length === 24 &&
    value.byHour.every(
      (row: unknown, index) => isFillRow(row) && row.hour === index,
    ) &&
    Array.isArray(value.byLeadTime) &&
    value.byLeadTime.length === LEAD_TIME_BUCKETS.length &&
    value.byLeadTime.every(
      (row: unknown, index) =>
        isFillRow(row) &&
        row.bucket === LEAD_TIME_BUCKETS[index] &&
        isCount(row.eligibleCancelled),
    )
  );
}

function isClinic(value: unknown): value is AdminClinicStats {
  return (
    isObject(value) &&
    typeof value.id === "number" &&
    Number.isSafeInteger(value.id) &&
    typeof value.name === "string" &&
    typeof value.slug === "string" &&
    all(value, ["createdAt", "lastActivityAt"], isDate) &&
    (value.plan === null ||
      value.plan === "TRIAL" ||
      value.plan === "SOLO" ||
      value.plan === "CLINIC") &&
    (value.subscriptionStatus === null ||
      (typeof value.subscriptionStatus === "string" &&
        [
          "TRIALING",
          "ACTIVE",
          "PAST_DUE",
          "CANCELED",
        ].includes(value.subscriptionStatus))) &&
    all(
      value,
      ["users", "services", "slots", "waitlistEntries", "offersSent", "offersClaimed"],
      isCount,
    )
  );
}

/** Never shows a response that does not follow the contract. */
export function isAdminStatsResponse(
  value: unknown,
  window: AdminStatsWindow,
): value is AdminStatsResponse {
  if (!isObject(value)) return false;
  const { totals, demoSessions } = value;
  return (
    isDate(value.generatedAt) &&
    isObject(totals) &&
    all(totals, ["realClinics", "internalClinics", "activeDemoClinics"], isCount) &&
    isObject(demoSessions) &&
    all(demoSessions, ["last7Days", "last30Days"], isCount) &&
    Array.isArray(demoSessions.daily) &&
    demoSessions.daily.every(
      (day: unknown) =>
        isObject(day) &&
        typeof day.date === "string" &&
        /^\d{4}-\d{2}-\d{2}$/.test(day.date) &&
        isCount(day.sessions),
    ) &&
    Array.isArray(value.realClinics) &&
    value.realClinics.every(isClinic) &&
    Array.isArray(value.internalClinics) &&
    value.internalClinics.every(isClinic) &&
    isSmsLatency(value.smsLatency, window) &&
    isFillByCancellation(value.fillByCancellation, window)
  );
}
