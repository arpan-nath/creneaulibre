"use client";

import { useLanguage } from "@/i18n/LanguageProvider";
import { axisMax, fillDailySessions } from "@/lib/adminStats";
import { formatCalendarDay, formatShortDay } from "@/lib/datetime";
import type { AdminDailySessions, AdminStatsResponse } from "@/types/api";
import { fill } from "../dashboard/shared";
import { card, sectionTitle } from "../styles";

export function DemoSessions({
  demoSessions,
  generatedAt,
}: {
  demoSessions: AdminStatsResponse["demoSessions"];
  generatedAt: string;
}) {
  const { t, lang } = useLanguage();
  const m = t.adminStats;
  const days = fillDailySessions(demoSessions.daily, generatedAt);
  const counts = [
    { label: m.last7Days, value: demoSessions.last7Days },
    { label: m.last30Days, value: demoSessions.last30Days },
  ];

  return (
    <section aria-labelledby="stats-demo-title" className={card}>
      <h2 id="stats-demo-title" className={sectionTitle}>
        {m.demoTitle}
      </h2>
      <dl className="mt-4 flex flex-wrap gap-x-10 gap-y-3">
        {counts.map(({ label, value }) => (
          <div key={label}>
            <dt className="text-sm font-medium text-stone-700">{label}</dt>
            <dd className="mt-1 text-2xl font-bold tracking-tight">
              {value.toLocaleString(`${lang}-CA`)}
            </dd>
          </div>
        ))}
      </dl>
      {days.length > 0 && (
        <>
          <h3 className="mt-6 text-sm font-medium text-stone-700">
            {m.chartTitle}
          </h3>
          <DailyChart days={days} />
          <details className="mt-4">
            <summary className="min-h-11 cursor-pointer rounded-lg py-2.5 text-sm font-semibold text-stone-700 hover:text-stone-950">
              {m.dailyValues}
            </summary>
            <dl className="mt-1 gap-x-10 text-sm sm:columns-2 lg:columns-3">
              {days.map(({ date, sessions }) => (
                <div
                  key={date}
                  className="flex break-inside-avoid justify-between gap-4 border-b border-stone-200 py-1.5"
                >
                  <dt className="text-stone-700">
                    {formatCalendarDay(date, lang)}
                  </dt>
                  <dd className="font-semibold tabular-nums">
                    {sessions.toLocaleString(`${lang}-CA`)}
                  </dd>
                </div>
              ))}
            </dl>
          </details>
        </>
      )}
    </section>
  );
}

/** A single image for screen readers: the list below it has the values. */
function DailyChart({ days }: { days: AdminDailySessions[] }) {
  const { t, lang } = useLanguage();
  const highest = Math.max(...days.map(({ sessions }) => sessions));
  const top = axisMax(highest);
  const last = days.length - 1;
  const number = (value: number) => value.toLocaleString(`${lang}-CA`);

  return (
    <div
      role="img"
      aria-label={fill(t.adminStats.chartLabel, {
        start: formatShortDay(days[0].date, lang),
        end: formatShortDay(days[last].date, lang),
        max: number(highest),
      })}
      className="mt-3 flex gap-2 text-xs text-stone-600"
    >
      <div className="flex h-36 flex-col justify-between text-right tabular-nums">
        {[top, top / 2, 0].map((tick) => (
          // No height, so that each number is centred on its line.
          <span key={tick} className="flex h-0 items-center justify-end">
            {number(tick)}
          </span>
        ))}
      </div>
      <div className="relative min-w-0 flex-1 pb-6">
        <div className="absolute inset-x-0 top-0 flex h-36 flex-col justify-between">
          <div className="h-0 border-t border-stone-200" />
          <div className="h-0 border-t border-stone-200" />
          <div className="h-0 border-t border-stone-300" />
        </div>
        <div className="relative flex h-36">
          {days.map(({ date, sessions }, index) => (
            // The whole column reacts to the pointer, not only the bar.
            <div
              key={date}
              className="group relative flex min-w-0 flex-1 items-end justify-center px-px"
            >
              <div
                data-bar={date}
                style={{ height: `${(sessions / top) * 100}%` }}
                className="w-full max-w-6 rounded-t bg-teal-700 group-hover:bg-teal-900 forced-colors:bg-[CanvasText]"
              />
              <div
                className={`pointer-events-none absolute bottom-full z-10 mb-1 hidden rounded-lg border border-stone-300 bg-surface px-2.5 py-1.5 whitespace-nowrap shadow-card group-hover:block ${edge(index, last)}`}
              >
                <span className="font-semibold text-stone-900 tabular-nums">
                  {number(sessions)}
                </span>{" "}
                {formatShortDay(date, lang)}
              </div>
              {/* One label a week, back from the last day, fits a phone. */}
              {(last - index) % 7 === 0 && (
                <span
                  className={`absolute top-full mt-1.5 whitespace-nowrap ${index === last ? "right-0" : "left-1/2 -translate-x-1/2"}`}
                >
                  {formatShortDay(date, lang)}
                </span>
              )}
            </div>
          ))}
        </div>
      </div>
    </div>
  );
}

/** Keeps the tooltip of the first and last days inside the chart. */
function edge(index: number, last: number): string {
  if (index < 5) return "left-0";
  return index > last - 5 ? "right-0" : "left-1/2 -translate-x-1/2";
}
