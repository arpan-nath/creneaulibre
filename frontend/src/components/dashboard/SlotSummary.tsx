"use client";

import { useLanguage } from "@/i18n/LanguageProvider";
import { formatDay, formatTimeRange } from "@/lib/datetime";
import type { SlotDto } from "@/types/api";

/** The slot a contextual panel is about. */
export function SlotSummary({
  slot,
  serviceName,
}: {
  slot: SlotDto;
  serviceName: string;
}) {
  const { lang } = useLanguage();
  return (
    <div>
      <p className="text-sm first-letter:uppercase">
        {formatDay(slot.startsAt, lang)}
      </p>
      <p className="text-lg font-bold tabular-nums">
        {formatTimeRange(slot.startsAt, slot.endsAt, lang)}
      </p>
      <p className="mt-1 font-semibold break-words">{serviceName}</p>
      <p className="text-sm break-words">{slot.practitionerName}</p>
    </div>
  );
}
