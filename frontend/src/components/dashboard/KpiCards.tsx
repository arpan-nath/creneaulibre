"use client";

import { useEffect, useState } from "react";
import { useLanguage } from "@/i18n/LanguageProvider";
import { getBilling } from "@/lib/api";
import { formatCadCents } from "@/lib/currency";
import { expireSession } from "@/lib/session";
import type { BillingStatusDto } from "@/types/api";
import { surface } from "../styles";
import { isAuthError } from "./shared";

type Figures = Pick<
  BillingStatusDto,
  | "savedRevenueCentsThisMonth"
  | "filledSlotsThisMonth"
  | "activeWaitlistCount"
>;

/** What CréneauLibre brings to the clinic. `figures` is null when unknown. */
export function KpiCards({
  figures,
  loading = false,
}: {
  figures: Figures | null;
  loading?: boolean;
}) {
  const { t, lang } = useLanguage();
  const b = t.billing;
  // An unknown amount is not 0 $: it shows as a dash, like missing figures.
  const savedCents = figures?.savedRevenueCentsThisMonth ?? null;
  const count = (value: number | undefined) =>
    (value ?? 0).toLocaleString(lang === "fr" ? "fr-CA" : "en-CA");

  const items = [
    {
      label: b.savedRevenue,
      value: savedCents === null ? null : formatCadCents(savedCents, lang),
      hint: t.dashboard.kpiRevenueHint,
      tone: "col-span-2 border-brand-strong bg-brand-strong text-white sm:col-span-1",
      muted: "text-white/90",
    },
    {
      label: b.filledSlots,
      value: figures && count(figures.filledSlotsThisMonth),
    },
    {
      label: b.activeWaitlist,
      value: figures && count(figures.activeWaitlistCount),
    },
  ];

  return (
    <dl className="grid grid-cols-2 gap-3 sm:grid-cols-3 sm:gap-4">
      {items.map(({ label, value, hint, tone = "", muted }) => (
        <div
          key={label}
          className={`${tone ? "rounded-2xl border shadow-card" : surface} ${tone} min-w-0 p-4 sm:p-5`}
        >
          <dt className={`text-sm font-medium ${muted ?? "text-stone-700"}`}>
            {label}
          </dt>
          <dd className="mt-2 text-3xl font-bold tracking-tight break-words tabular-nums sm:text-4xl">
            {loading ? (
              <span
                aria-hidden="true"
                className={`block h-9 w-20 rounded-lg motion-safe:animate-pulse sm:h-10 ${tone ? "bg-brand" : "bg-stone-200"}`}
              />
            ) : (
              (value ?? "—")
            )}
          </dd>
          {hint && <dd className={`mt-1.5 text-sm ${muted}`}>{hint}</dd>}
        </div>
      ))}
    </dl>
  );
}

/**
 * Results of the clinic: above its slots on desktop, below them on a phone. They are read apart from the lists: a
 * failure here never blocks the rest of the page.
 */
export function RoiBanner({
  clinicId,
  epoch,
  version,
  waiting = false,
}: {
  clinicId: number;
  epoch: number;
  /** Changes when the figures have to be read again. */
  version: number;
  /** The schedule, above the results on a phone, is still loading. */
  waiting?: boolean;
}) {
  const { t } = useLanguage();
  const d = t.dashboard;
  const [figures, setFigures] = useState<Figures | null>(null);
  const [failed, setFailed] = useState(false);
  const loading = !figures && !failed;

  useEffect(() => {
    const controller = new AbortController();
    const { signal } = controller;
    getBilling(clinicId, signal).then(
      (billing) => {
        if (signal.aborted) return;
        setFigures(billing);
        setFailed(false);
      },
      (error: unknown) => {
        if (signal.aborted) return;
        if (isAuthError(error)) expireSession(epoch);
        // Figures already displayed stay there: they are still the best known.
        else setFailed(true);
      },
    );
    return () => controller.abort();
  }, [clinicId, epoch, version]);

  return (
    <section
      aria-labelledby="kpi-title"
      className={`mt-8 lg:order-first lg:mt-0 lg:mb-6 ${waiting ? "max-lg:hidden" : ""}`}
    >
      <h2 id="kpi-title" className="sr-only">
        {d.kpiTitle}
      </h2>
      <KpiCards figures={figures} loading={loading} />
      <p
        role="status"
        className={loading ? "sr-only" : "text-sm text-stone-600 not-empty:mt-2"}
      >
        {loading ? d.kpiLoading : !figures && d.kpiUnavailable}
      </p>
    </section>
  );
}
