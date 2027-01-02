import type {
  AdminFillByCancellation,
  AdminSmsLatency,
  AdminStatsWindow,
} from "@/types/api";

/** Fictitious aggregates. */
export function deliveryStats(
  window: AdminStatsWindow = "7d",
  empty = false,
): { smsLatency: AdminSmsLatency; fillByCancellation: AdminFillByCancellation } {
  if (empty) {
    return {
      smsLatency: {
        window,
        count: 0,
        p50Ms: null,
        p95Ms: null,
        under30sPct: null,
        failedPct: null,
        queueP50Ms: null,
        queueP95Ms: null,
        carrierP50Ms: null,
        carrierP95Ms: null,
        unresolvedCount: 0,
      },
      fillByCancellation: {
        window,
        totalCancelled: 0,
        filled: 0,
        unfilled: 0,
        fillRatePct: null,
        byHour: Array.from({ length: 24 }, (_, hour) => ({
          hour,
          cancelled: 0,
          filled: 0,
          fillRatePct: null,
        })),
        byLeadTime: (["LT_2H", "H2_6", "H6_24", "GE_24H"] as const).map(
          (bucket) => ({
            bucket,
            cancelled: 0,
            filled: 0,
            fillRatePct: null,
            eligibleCancelled: 0,
          }),
        ),
        fillRateGe2hPct: null,
        eligibleCancelled: 0,
        fillRateGe2hEligiblePct: null,
      },
    };
  }
  return {
    smsLatency: {
      window,
      count: 20,
      p50Ms: 11000,
      p95Ms: 20900,
      under30sPct: 85.7,
      failedPct: 4.8,
      queueP50Ms: 1000,
      queueP95Ms: 1900,
      carrierP50Ms: 10000,
      carrierP95Ms: 19000,
      unresolvedCount: 0,
    },
    fillByCancellation: {
      window,
      totalCancelled: 8,
      filled: 3,
      unfilled: 5,
      fillRatePct: 37.5,
      byHour: Array.from({ length: 24 }, (_, hour) => {
        if (hour === 9) return { hour, cancelled: 5, filled: 3, fillRatePct: 60 };
        if (hour === 22)
          return { hour, cancelled: 3, filled: 0, fillRatePct: 0 };
        return { hour, cancelled: 0, filled: 0, fillRatePct: null };
      }),
      byLeadTime: [
        { bucket: "LT_2H", cancelled: 2, filled: 0, fillRatePct: 0, eligibleCancelled: 1 },
        { bucket: "H2_6", cancelled: 2, filled: 1, fillRatePct: 50, eligibleCancelled: 1 },
        { bucket: "H6_24", cancelled: 3, filled: 1, fillRatePct: 33.3, eligibleCancelled: 2 },
        { bucket: "GE_24H", cancelled: 1, filled: 1, fillRatePct: 100, eligibleCancelled: 1 },
      ],
      fillRateGe2hPct: 50,
      eligibleCancelled: 4,
      fillRateGe2hEligiblePct: 75,
    },
  };
}
