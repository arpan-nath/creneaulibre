"use client";

import { useLanguage } from "@/i18n/LanguageProvider";
import { planLabel, statusLabel } from "@/lib/adminStats";
import { formatShortDate } from "@/lib/datetime";
import type { AdminClinicStats } from "@/types/api";
import { Badge, fill, type BadgeTone } from "../dashboard/shared";
import { surface } from "../styles";

const NONE = "—";

/** Too wide for a phone: it scrolls in its own frame, never the page. */
export function ClinicTable({
  label,
  clinics,
}: {
  label: string;
  clinics: AdminClinicStats[];
}) {
  const { t, lang } = useLanguage();
  const m = t.adminStats;
  const texts = [m.columnName, m.columnCreatedAt, m.columnPlan];
  const numbers = [
    m.columnUsers,
    m.columnServices,
    m.columnSlots,
    m.columnWaitlist,
    m.columnOffersSent,
    m.columnOffersClaimed,
  ];

  return (
    <div
      role="region"
      aria-label={fill(m.scrollableTable, { title: label })}
      // Lets the keyboard scroll it.
      tabIndex={0}
      className={`${surface} overflow-x-auto`}
    >
      <table aria-label={label} className="w-full min-w-5xl text-sm">
        <thead className="text-stone-600">
          <tr>
            {texts.map((text) => (
              <th key={text} scope="col" className={`${cell} text-left font-semibold`}>
                {text}
              </th>
            ))}
            {numbers.map((text) => (
              <th key={text} scope="col" className={`${cell} text-right font-semibold`}>
                {text}
              </th>
            ))}
            <th scope="col" className={`${cell} text-left font-semibold`}>
              {m.columnLastActivity}
            </th>
          </tr>
        </thead>
        <tbody>
          {clinics.map((clinic) => (
            <tr key={clinic.id} className="border-t border-stone-200">
              <th
                scope="row"
                className={`${cell} max-w-56 min-w-36 text-left font-semibold wrap-anywhere`}
              >
                {clinic.name}
              </th>
              <DateCell iso={clinic.createdAt} />
              <td className={cell}>
                <Subscription clinic={clinic} />
              </td>
              {[
                clinic.users,
                clinic.services,
                clinic.slots,
                clinic.waitlistEntries,
                clinic.offersSent,
                clinic.offersClaimed,
              ].map((value, index) => (
                <td
                  key={numbers[index]}
                  className={`${cell} text-right tabular-nums`}
                >
                  {value.toLocaleString(`${lang}-CA`)}
                </td>
              ))}
              <DateCell iso={clinic.lastActivityAt} />
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

const cell = "px-3 py-3 first:pl-4 last:pr-4";

function DateCell({ iso }: { iso: string }) {
  const { lang } = useLanguage();
  return (
    <td className={`${cell} whitespace-nowrap tabular-nums`}>
      <time dateTime={iso}>{formatShortDate(iso, lang)}</time>
    </td>
  );
}

function statusTone(status: AdminClinicStats["subscriptionStatus"]): BadgeTone {
  switch (status) {
    case "ACTIVE":
      return "success";
    case "TRIALING":
      return "neutral";
    case "PAST_DUE":
      return "danger";
    default:
      return "muted";
  }
}

function Subscription({ clinic }: { clinic: AdminClinicStats }) {
  const { t } = useLanguage();
  const plan = planLabel(clinic.plan, t.billing);
  const status = statusLabel(clinic.subscriptionStatus, t.billing);
  if (!plan && !status) return NONE;
  return (
    <span className="inline-flex flex-col items-start gap-1 whitespace-nowrap">
      {plan ?? NONE}
      {status ? (
        <Badge tone={statusTone(clinic.subscriptionStatus)} label={status} />
      ) : (
        <span>{NONE}</span>
      )}
    </span>
  );
}
