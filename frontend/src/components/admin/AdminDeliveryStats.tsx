"use client";

import { useLanguage } from "@/i18n/LanguageProvider";
import { adminDeliveryTexts } from "@/i18n/adminDeliveryStats";
import {
  formatStatCount,
  formatStatPercent,
  formatStatSeconds,
} from "@/lib/adminDeliveryStats";
import type { AdminStatsResponse, AdminStatsWindow } from "@/types/api";
import { fill } from "../dashboard/shared";
import { secondaryButton, sectionTitle, surface } from "../styles";

export function AdminWindowSelector({
  value,
  onChange,
}: {
  value: AdminStatsWindow;
  onChange: (value: AdminStatsWindow) => void;
}) {
  const { lang } = useLanguage();
  const m = adminDeliveryTexts[lang];
  return (
    <div className="min-w-0">
      <div role="group" aria-label={m.period} className="flex flex-wrap items-center gap-2">
        <span className="mr-1 text-sm font-semibold text-stone-800" aria-hidden="true">
          {m.period}
        </span>
        {(
          [
            ["7d", m.seven],
            ["30d", m.thirty],
          ] as const
        ).map(([period, label]) => (
          <button
            key={period}
            type="button"
            aria-pressed={value === period}
            onClick={() => onChange(period)}
            className={
              secondaryButton +
              (value === period
                ? " border-brand-strong ring-2 ring-brand-strong font-semibold"
                : "")
            }
          >
            {label}
          </button>
        ))}
      </div>
      <p className="mt-2 text-sm text-stone-600">{m.periodNote}</p>
    </div>
  );
}

const cell = "px-2 py-2 align-top sm:px-3";

export function AdminDeliveryStats({
  smsLatency: sms,
  fillByCancellation: data,
}: Pick<AdminStatsResponse, "smsLatency" | "fillByCancellation">) {
  const { lang, t } = useLanguage();
  const m = adminDeliveryTexts[lang];
  const percent = (value: number | null) => formatStatPercent(value, lang);
  const count = (value: number | null) => formatStatCount(value, lang);
  const colon = lang === "fr" ? " : " : ": ";
  const noSms =
    sms.count === 0 &&
    sms.p50Ms === null &&
    sms.p95Ms === null &&
    sms.under30sPct === null &&
    sms.failedPct === null;

  return (
    <div className="min-w-0 space-y-8">
      <section aria-labelledby="stats-sms-title" className="min-w-0">
        <h2 id="stats-sms-title" className={sectionTitle + " mb-4"}>
          {m.sms}
        </h2>
        {noSms ? (
          <p className="text-stone-700">{m.empty}</p>
        ) : (
          <>
            <dl className="grid grid-cols-2 gap-3 lg:grid-cols-4">
              {[
                [m.p50, formatStatSeconds(sms.p50Ms, lang)],
                [m.p95, formatStatSeconds(sms.p95Ms, lang)],
                [m.under30, percent(sms.under30sPct)],
                [m.failed, percent(sms.failedPct)],
              ].map(([label, value]) => (
                <div key={label} className={surface + " min-w-0 p-4"}>
                  <dt className="text-sm font-medium text-stone-700">{label}</dt>
                  <dd className="mt-2 text-2xl font-bold break-words tabular-nums">
                    {value}
                  </dd>
                </div>
              ))}
            </dl>
            <p className="mt-2 text-sm text-stone-600">{m.smsNote}</p>
          </>
        )}
      </section>

      <section aria-labelledby="stats-fill-title" className="min-w-0">
        <h2 id="stats-fill-title" className={sectionTitle + " mb-4"}>
          {m.fill}
        </h2>
        {data.totalCancelled === 0 ? (
          <p className="text-stone-700">{m.empty}</p>
        ) : (
          <div className="min-w-0 space-y-6">
            <div>
              <dl className="grid grid-cols-1 gap-3 sm:grid-cols-2">
                <div className={surface + " min-w-0 p-4"}>
                  <dt className="text-sm font-medium text-stone-700">{m.fillGe2h}</dt>
                  <dd className="mt-2 text-2xl font-bold break-words tabular-nums">
                    {percent(data.fillRateGe2hPct)}
                  </dd>
                  <dd className="mt-1 text-sm text-stone-700">
                    {m.target + colon + percent(40)}
                  </dd>
                </div>
                <div className={surface + " min-w-0 p-4"}>
                  <dt className="text-sm font-medium text-stone-700">{m.fillEligible}</dt>
                  <dd className="mt-2 text-2xl font-bold break-words tabular-nums">
                    {percent(data.fillRateGe2hEligiblePct)}
                  </dd>
                  <dd className="mt-1 text-sm text-stone-700">
                    {m.eligible + colon + count(data.eligibleCancelled)}
                  </dd>
                </div>
              </dl>
              <p className="mt-2 text-sm text-stone-600">{m.eligibleNote}</p>
            </div>

            <div className="min-w-0">
              <h3 className="mb-1 text-lg font-semibold">{m.hour}</h3>
              <p className="mb-3 text-sm text-stone-600">{m.hourNote}</p>
              <StatsTable
                label={m.hour}
                region={fill(t.adminStats.scrollableTable, { title: m.hour })}
                columns={[m.hourColumn, m.cancelled, m.filled, m.rate]}
                rows={data.byHour.map((row) => [
                  lang === "fr"
                    ? row.hour + " h"
                    : String(row.hour).padStart(2, "0") + ":00",
                  count(row.cancelled),
                  count(row.filled),
                  percent(row.fillRatePct),
                ])}
              />
            </div>

            <div className="min-w-0">
              <h3 className="mb-3 text-lg font-semibold">{m.lead}</h3>
              <StatsTable
                label={m.lead}
                region={fill(t.adminStats.scrollableTable, { title: m.lead })}
                columns={[m.leadColumn, m.cancelled, m.filled, m.rate]}
                rows={data.byLeadTime.map((row) => [
                  m[row.bucket],
                  count(row.cancelled),
                  count(row.filled),
                  percent(row.fillRatePct),
                ])}
              />
            </div>
          </div>
        )}
      </section>
    </div>
  );
}

function StatsTable({
  label,
  region,
  columns,
  rows,
}: {
  label: string;
  region: string;
  columns: string[];
  rows: string[][];
}) {
  return (
    <div
      role="region"
      aria-label={region}
      tabIndex={0}
      className={surface + " w-full max-w-full overflow-x-auto"}
    >
      <table aria-label={label} className="w-full text-sm tabular-nums">
        <thead className="text-stone-600">
          <tr>
            {columns.map((column, index) => (
              <th
                key={column}
                scope="col"
                className={cell + " font-semibold " + (index === 0 ? "text-left" : "text-right")}
              >
                {column}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {rows.map((row) => (
            <tr key={row[0]} className="border-t border-stone-200">
              <th scope="row" className={cell + " min-w-16 text-left font-semibold"}>
                {row[0]}
              </th>
              {row.slice(1).map((value, index) => (
                <td key={index} className={cell + " text-right"}>
                  {value}
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
