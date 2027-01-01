"use client";

import { useId, useState } from "react";
import type { Dictionary } from "@/i18n/dictionaries";
import { useLanguage } from "@/i18n/LanguageProvider";
import { formatTimeAgo } from "@/lib/datetime";
import { useNow } from "@/lib/useNow";
import type {
  DeliveryChannel,
  DeliveryItem,
  DeliveryStatus as Status,
} from "@/types/api";
import { FormAlert } from "../fields";
import { infoBox, secondaryButton } from "../styles";
import {
  Badge,
  CHANNEL_BADGES,
  fill,
  stack,
  type BadgeTone,
  type MessageKey,
} from "./shared";
import {
  useSlotDeliveries,
  type SlotDeliveriesOptions,
} from "./useSlotDeliveries";

interface StatusTexts {
  label: MessageKey;
  tone: BadgeTone;
  one: MessageKey;
  many: MessageKey;
}

const STATUSES: Record<Status, StatusTexts> = {
  DELIVERED: {
    label: "deliveryDelivered",
    tone: "success",
    one: "countDeliveredOne",
    many: "countDeliveredMany",
  },
  SENT: {
    label: "deliverySent",
    tone: "neutral",
    one: "countSentOne",
    many: "countSentMany",
  },
  PENDING: {
    label: "deliveryPending",
    tone: "warning",
    one: "countPendingOne",
    many: "countPendingMany",
  },
  FAILED: {
    label: "deliveryFailed",
    tone: "danger",
    one: "countFailedOne",
    many: "countFailedMany",
  },
  CANCELLED: {
    label: "deliveryCancelled",
    tone: "muted",
    one: "countCancelledOne",
    many: "countCancelledMany",
  },
};

const SUMMARY_ORDER: readonly Status[] = [
  "DELIVERED",
  "SENT",
  "PENDING",
  "FAILED",
  "CANCELLED",
];

/** The delivery of an email cannot be confirmed: it stays shown as sent. */
function shownStatus({ channel, status }: DeliveryItem): Status {
  return channel === "EMAIL" && status === "DELIVERED" ? "SENT" : status;
}

/** From the items: the summary of the API counts emails as delivered. */
function summarize(items: DeliveryItem[], d: Dictionary["dashboard"]): string {
  return SUMMARY_ORDER.flatMap((status) => {
    const count = items.filter((item) => shownStatus(item) === status).length;
    const { one, many } = STATUSES[status];
    return count > 0 ? [fill(d[count === 1 ? one : many], { count })] : [];
  }).join(" · ");
}

/** Whether the notifications of a slot reached the patients. */
export function DeliveryStatus(props: SlotDeliveriesOptions) {
  const { t } = useLanguage();
  const d = t.dashboard;
  const titleId = useId();
  const detailsId = useId();
  const [expanded, setExpanded] = useState(false);
  const { items, loading, error, retrying, retry } = useSlotDeliveries(props);
  const unavailable = error === "deliveriesUnavailable";
  const hasItems = items !== null && items.length > 0;

  function statusText(): string | null {
    if (hasItems) return summarize(items, d);
    if (unavailable) return d.deliveriesUnavailable;
    if (items) return d.deliveriesEmpty;
    return loading ? d.deliveriesLoading : null;
  }

  return (
    <section
      aria-labelledby={titleId}
      className={`border-t border-stone-200 pt-4 ${stack}`}
    >
      <h3 id={titleId} className="font-semibold">
        {d.deliveriesTitle}
      </h3>
      {/* Only announced when the text changes, not at every read. */}
      <p
        role="status"
        aria-live="polite"
        className={
          hasItems
            ? "w-fit max-w-full rounded-xl bg-stone-100 px-3 py-1.5 text-sm font-semibold text-stone-800 tabular-nums"
            : "text-sm text-stone-700"
        }
      >
        {statusText()}
      </p>
      {unavailable && hasItems && (
        <p className={infoBox}>{d.deliveriesUnavailable}</p>
      )}
      <FormAlert message={error && !unavailable && d[error]} />
      {error && !unavailable && !retrying && (
        <button
          type="button"
          onClick={retry}
          className={`${secondaryButton} w-full`}
        >
          {d.retry}
        </button>
      )}
      {hasItems && (
        <>
          <button
            type="button"
            aria-expanded={expanded}
            aria-controls={detailsId}
            onClick={() => setExpanded((current) => !current)}
            className={`${secondaryButton} w-full`}
          >
            {expanded ? d.deliveriesHide : d.deliveriesShow}
          </button>
          <div id={detailsId} hidden={!expanded}>
            {expanded && <DeliveryList items={items} />}
          </div>
        </>
      )}
    </section>
  );
}

function DeliveryList({ items }: { items: DeliveryItem[] }) {
  const { t } = useLanguage();
  const now = useNow();
  return (
    <>
      {items.some(({ channel }) => channel === "EMAIL") && (
        <p className={infoBox}>{t.dashboard.deliveriesEmailNote}</p>
      )}
      <ul className="divide-y divide-stone-200">
        {items.map((item) => (
          <DeliveryLine key={item.id} item={item} now={now} />
        ))}
      </ul>
    </>
  );
}

function DeliveryLine({ item, now }: { item: DeliveryItem; now: number }) {
  const { t, lang } = useLanguage();
  const d = t.dashboard;
  const { channel, recipient, updatedAt } = item;
  const status = shownStatus(item);
  const { label, tone } = STATUSES[status];

  return (
    <li className="flex items-start gap-3 py-3">
      <ChannelIcon channel={channel} />
      <div className="min-w-0 flex-1">
        <div className="flex items-start justify-between gap-3">
          <p className="min-w-0 font-semibold wrap-anywhere">
            <span className="sr-only">{d[CHANNEL_BADGES[channel]]} </span>
            <span>{recipient.displayName}</span>
          </p>
          <Badge tone={tone} label={d[label]} />
        </div>
        <div className="mt-1 flex flex-wrap justify-between gap-x-3 text-sm text-stone-700">
          <span className="min-w-0 wrap-anywhere">
            {recipient.maskedContact}
          </span>
          <time dateTime={updatedAt}>
            {formatTimeAgo(updatedAt, now, lang) ?? d.deliveryJustNow}
          </time>
        </div>
        {status === "FAILED" && (
          <p className="mt-1.5 text-sm text-stone-700">{d.deliveryFailedHint}</p>
        )}
      </div>
    </li>
  );
}

function ChannelIcon({ channel }: { channel: DeliveryChannel }) {
  return (
    <svg
      aria-hidden="true"
      viewBox="0 0 24 24"
      className="mt-0.5 size-5 shrink-0 text-stone-600"
      fill="none"
      stroke="currentColor"
      strokeWidth="2"
      strokeLinecap="round"
      strokeLinejoin="round"
    >
      {channel === "SMS" ? (
        <path d="M4 5h16v11H10l-4 4v-4H4zM8 10.5h8" />
      ) : (
        <path d="M3 6h18v12H3zM3 7l9 6.5L21 7" />
      )}
    </svg>
  );
}
