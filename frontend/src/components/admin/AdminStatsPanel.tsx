"use client";

import { notFound } from "next/navigation";
import { useEffect, useState } from "react";
import { useLanguage } from "@/i18n/LanguageProvider";
import { adminDeliveryTexts } from "@/i18n/adminDeliveryStats";
import {
  isAdminStatsResponse,
} from "@/lib/adminDeliveryStats";
import { ApiError, getAdminStats, isRateLimited } from "@/lib/api";
import { showAdminStatsTitle } from "@/lib/adminStatsTitle";
import { formatDateTime } from "@/lib/datetime";
import { expireSession } from "@/lib/session";
import type { AdminStatsResponse, AdminStatsWindow } from "@/types/api";
import { emptyList, fill, isAuthError, isForbidden } from "../dashboard/shared";
import { FormAlert } from "../fields";
import { LoadingCard } from "../RequireSession";
import { card, primaryButton, secondaryButton, sectionTitle, surface } from "../styles";
import { AdminDeliveryStats, AdminWindowSelector } from "./AdminDeliveryStats";
import { ClinicTable } from "./ClinicTable";
import { DemoSessions } from "./DemoSessions";

/** Outcome of the last read that ended. */
interface Outcome {
  version: number;
  error: "notFound" | "rateLimited" | "invalid" | "unknown" | null;
}

/**
 * Until the API accepts the user, nothing here may tell what the page is: anyone
 * else must only see a page that does not exist.
 */
export function AdminStatsPanel({ epoch }: { epoch: number }) {
  const { t, lang } = useLanguage();
  const m = t.adminStats;
  /** Changes to read the figures again. */
  const [version, setVersion] = useState(0);
  const [period, setPeriod] = useState<AdminStatsWindow>("7d");
  const [outcome, setOutcome] = useState<Outcome | null>(null);
  /** Kept when a later read fails. */
  const [data, setData] = useState<AdminStatsResponse | null>(null);
  const loading = outcome?.version !== version;

  const confirmed = data !== null;
  useEffect(() => {
    if (confirmed) return showAdminStatsTitle();
  }, [confirmed]);

  useEffect(() => {
    const controller = new AbortController();
    const { signal } = controller;
    getAdminStats(signal, period).then(
      (stats: unknown) => {
        if (signal.aborted) return;
        if (!isAdminStatsResponse(stats, period)) {
          setOutcome({ version, error: "invalid" });
          return;
        }
        setData(stats);
        setOutcome({ version, error: null });
      },
      (cause: unknown) => {
        if (signal.aborted) return;
        if (isAuthError(cause)) {
          // RequireSession then sends the visitor to /login, and back here after.
          expireSession(epoch);
          return;
        }
        let error: Outcome["error"] = "unknown";
        if (isNotFound(cause) || isForbidden(cause)) error = "notFound";
        else if (isRateLimited(cause)) error = "rateLimited";
        setOutcome({ version, error });
      },
    );
    return () => controller.abort();
  }, [version, epoch, period]);

  // It only works while rendering, not in the promise above.
  if (outcome?.error === "notFound") notFound();

  const error = loading ? null : outcome.error;

  function refresh() {
    setVersion((current) => current + 1);
  }

  function changePeriod(next: AdminStatsWindow) {
    if (next === period) return;
    setPeriod(next);
    setVersion((current) => current + 1);
  }

  if (!data) {
    if (!error) return <LoadingCard label={m.loading} />;
    return (
      <div className={card}>
        <FormAlert
          message={
            error === "rateLimited"
              ? t.dashboard.errorRateLimited
              : error === "invalid"
                ? adminDeliveryTexts[lang].invalid
                : m.loadFailed
          }
        />
        <button
          type="button"
          onClick={refresh}
          className={`${primaryButton} mt-5 w-full sm:w-auto`}
        >
          {m.retry}
        </button>
      </div>
    );
  }

  return (
    <>
      <div className="mb-6 flex flex-wrap items-center justify-between gap-3">
        <div className="min-w-0">
          <h1 className="text-2xl font-bold tracking-tight sm:text-3xl">
            {m.title}
          </h1>
          <p role="status" className="mt-0.5 text-sm text-stone-700">
            {fill(m.generatedAt, { date: formatDateTime(data.generatedAt, lang) })}
          </p>
        </div>
        <button
          type="button"
          disabled={loading}
          onClick={refresh}
          className={secondaryButton}
        >
          {loading ? m.refreshing : m.refresh}
        </button>
      </div>

      {error && (
        <div className="mb-6">
          <FormAlert
            message={
              error === "rateLimited"
                ? t.dashboard.errorRateLimited
                : error === "invalid"
                  ? adminDeliveryTexts[lang].invalid
                  : m.refreshFailed
            }
          />
          {(error === "invalid" || data.smsLatency.window !== period) && (
            <button
              type="button"
              onClick={refresh}
              className={secondaryButton + " mt-3 w-full sm:w-auto"}
            >
              {m.retry}
            </button>
          )}
        </div>
      )}

      <div
        aria-busy={loading}
        className={`space-y-8 transition-opacity ${loading ? "opacity-60" : ""}`}
      >
        <Totals totals={data.totals} />
        <div className="min-w-0 space-y-6">
          <AdminWindowSelector value={period} onChange={changePeriod} />
          {outcome?.error !== "invalid" &&
          data.smsLatency.window === period ? (
            <AdminDeliveryStats
              smsLatency={data.smsLatency}
              fillByCancellation={data.fillByCancellation}
            />
          ) : loading ? (
            <p role="status" className="text-stone-700">
              {adminDeliveryTexts[lang].loading}
            </p>
          ) : null}
        </div>
        <DemoSessions
          demoSessions={data.demoSessions}
          generatedAt={data.generatedAt}
        />

        <section aria-labelledby="stats-real-title">
          <h2 id="stats-real-title" className={`${sectionTitle} mb-4`}>
            {m.realClinics}
          </h2>
          {data.realClinics.length > 0 ? (
            <ClinicTable label={m.realClinics} clinics={data.realClinics} />
          ) : (
            <p className={emptyList}>{m.noRealClinics}</p>
          )}
        </section>

        <details>
          <summary className="min-h-11 cursor-pointer rounded-lg py-2.5 font-semibold text-stone-700 hover:text-stone-950">
            <h2 className="inline">{m.internalClinics}</h2>
          </summary>
          <div className="mt-2">
            {data.internalClinics.length > 0 ? (
              <ClinicTable
                label={m.internalClinics}
                clinics={data.internalClinics}
              />
            ) : (
              <p className="text-stone-700">{m.noInternalClinics}</p>
            )}
          </div>
        </details>
      </div>
    </>
  );
}

function isNotFound(error: unknown): boolean {
  return error instanceof ApiError && error.status === 404;
}

/** Same look as the results of a clinic (KpiCards). */
function Totals({ totals }: { totals: AdminStatsResponse["totals"] }) {
  const { t, lang } = useLanguage();
  const m = t.adminStats;
  const items = [
    {
      label: m.realClinics,
      value: totals.realClinics,
      box: "col-span-2 rounded-2xl border border-brand-strong bg-brand-strong text-white shadow-card sm:col-span-1",
      muted: "text-white/90",
    },
    { label: m.internalClinics, value: totals.internalClinics },
    { label: m.activeDemos, value: totals.activeDemoClinics },
  ];

  return (
    <section aria-labelledby="stats-totals-title">
      <h2 id="stats-totals-title" className="sr-only">
        {m.totalsTitle}
      </h2>
      <dl className="grid grid-cols-2 gap-3 sm:grid-cols-3 sm:gap-4">
        {items.map(({ label, value, box = surface, muted }) => (
          <div key={label} className={`${box} min-w-0 p-4 sm:p-5`}>
            <dt className={`text-sm font-medium ${muted ?? "text-stone-700"}`}>
              {label}
            </dt>
            <dd className="mt-2 text-3xl font-bold tracking-tight break-words tabular-nums sm:text-4xl">
              {value.toLocaleString(`${lang}-CA`)}
            </dd>
          </div>
        ))}
      </dl>
    </section>
  );
}
