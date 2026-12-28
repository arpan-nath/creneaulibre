"use client";

import { useLanguage } from "@/i18n/LanguageProvider";
import {
  addDays,
  formatCalendarDay,
  formatWeek,
  formatWeekday,
  startOfWeek,
} from "@/lib/datetime";
import type { SlotDto } from "@/types/api";
import { secondaryButton } from "../styles";
import { fill } from "./shared";

interface WeekPickerProps {
  /** Selected day ("2026-12-29"): its week is the one displayed. */
  day: string;
  today: string;
  slotsByDay: ReadonlyMap<string, SlotDto[]>;
  onSelect: (day: string) => void;
}

/** Monday to Sunday. The arrows move to the same day of another week. */
export function WeekPicker({
  day,
  today,
  slotsByDay,
  onSelect,
}: WeekPickerProps) {
  const { t, lang } = useLanguage();
  const d = t.dashboard;
  const monday = startOfWeek(day);

  function countLabel(count: number): string {
    if (count === 0) return d.dayCountNone;
    return fill(count === 1 ? d.dayCountOne : d.dayCountMany, { count });
  }

  return (
    <div>
      <div className="mb-2 flex flex-wrap items-center justify-between gap-2">
        <p className="text-sm font-semibold text-stone-700 tabular-nums">
          {formatWeek(monday, lang)}
        </p>
        <div className="flex flex-wrap gap-2">
          <Arrow
            label={d.weekPrevious}
            path="m15 6-6 6 6 6"
            onClick={() => onSelect(addDays(day, -7))}
          />
          <button
            type="button"
            onClick={() => onSelect(today)}
            className={secondaryButton}
          >
            {d.today}
          </button>
          <Arrow
            label={d.weekNext}
            path="m9 6 6 6-6 6"
            onClick={() => onSelect(addDays(day, 7))}
          />
        </div>
      </div>
      <div
        role="group"
        aria-label={d.weekPicker}
        className="grid grid-cols-7 gap-0.5 rounded-xl bg-stone-200/70 p-1 sm:gap-1"
      >
        {Array.from({ length: 7 }, (_, index) => {
          const date = addDays(monday, index);
          const slots = slotsByDay.get(date) ?? [];
          const offering = slots.some(({ status }) => status === "OPEN");
          return (
            <button
              key={date}
              type="button"
              aria-pressed={date === day}
              aria-current={date === today ? "date" : undefined}
              aria-label={[
                formatCalendarDay(date, lang),
                countLabel(slots.length),
                offering && d.dayOffering,
              ]
                .filter(Boolean)
                .join(", ")}
              onClick={() => onSelect(date)}
              className="flex min-h-16 min-w-0 flex-col items-center justify-center rounded-lg py-1.5 leading-tight text-stone-700 transition-colors hover:bg-surface/60 aria-pressed:bg-brand aria-pressed:text-white"
            >
              <span className="text-[0.8125rem]">
                {formatWeekday(date, lang)}
              </span>
              <span
                className={`text-lg font-bold tabular-nums ${date === today ? "underline decoration-2 underline-offset-4" : ""}`}
              >
                {Number(date.slice(8))}
              </span>
              <span
                className={`mt-0.5 rounded-full px-0.5 text-[0.6875rem] font-semibold whitespace-nowrap xl:px-1.5 xl:text-xs ${
                  offering ? "bg-amber-200 text-amber-950" : ""
                } ${slots.length === 0 ? "opacity-70" : ""}`}
              >
                {offering
                  ? d.dayOffering
                  : slots.length > 0
                    ? fill(
                        slots.length === 1 ? d.dayBadgeOne : d.dayBadgeMany,
                        { count: slots.length },
                      )
                    : "–"}
              </span>
            </button>
          );
        })}
      </div>
    </div>
  );
}

function Arrow({
  label,
  path,
  onClick,
}: {
  label: string;
  path: string;
  onClick: () => void;
}) {
  return (
    <button
      type="button"
      aria-label={label}
      onClick={onClick}
      className={`${secondaryButton} w-11 px-0!`}
    >
      <svg
        aria-hidden="true"
        viewBox="0 0 24 24"
        className="size-5"
        fill="none"
        stroke="currentColor"
        strokeWidth="2.5"
        strokeLinecap="round"
        strokeLinejoin="round"
      >
        <path d={path} />
      </svg>
    </button>
  );
}
