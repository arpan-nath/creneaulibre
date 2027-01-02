"use client";

import { Component, useId, useState, type ReactNode } from "react";
import type { Dictionary } from "@/i18n/dictionaries";
import { useLanguage } from "@/i18n/LanguageProvider";
import { formatTimeAgo } from "@/lib/datetime";
import { useNow } from "@/lib/useNow";
import type { DeliveryItem, DeliveryStatus as Status } from "@/types/api";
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

/** A status that is new to this frontend. */
const UNKNOWN_STATUS: StatusTexts = {
  label: "deliveryUnknown",
  tone: "neutral",
  one: "countUnknownOne",
  many: "countUnknownMany",
};

const SUMMARY_ORDER: readonly Status[] = [
  "DELIVERED",
  "SENT",
  "PENDING",
  "FAILED",
  "CANCELLED",
];

/**
 * Null if unknown: the type follows the contract, but the value comes from the
 * network. The delivery of an email cannot be confirmed: it stays shown as sent.
 */
function shownStatus({ channel, status }: DeliveryItem): Status | null {
  if (!SUMMARY_ORDER.includes(status)) return null;
  // Only an SMS delivery is confirmed: any other channel stays shown as sent.
  return channel !== "SMS" && status === "DELIVERED" ? "SENT" : status;
}

/** From the items: the summary of the API counts emails as delivered. */
function summarize(items: DeliveryItem[], d: Dictionary["dashboard"]): string {
  return [...SUMMARY_ORDER, null].flatMap((status) => {
    const count = items.filter((item) => shownStatus(item) === status).length;
    const { one, many } = status ? STATUSES[status] : UNKNOWN_STATUS;
    return count > 0 ? [fill(d[count === 1 ? one : many], { count })] : [];
  }).join(" · ");
}

/**
 * Whether the notifications of a slot reached the patients. If it crashes, the
 * rest of the dashboard stays on screen.
 */
export function DeliveryStatus(props: SlotDeliveriesOptions) {
  return (
    <DeliveryBoundary>
      <Deliveries {...props} />
    </DeliveryBoundary>
  );
}

/** Trying again mounts the content again, which reads the deliveries again. */
class DeliveryBoundary extends Component<
  { children: ReactNode },
  { crashed: boolean }
> {
  state = { crashed: false };

  static getDerivedStateFromError() {
    return { crashed: true };
  }

  render() {
    if (!this.state.crashed) return this.props.children;
    return <DeliveryCrash onRetry={() => this.setState({ crashed: false })} />;
  }
}

function DeliveryCrash({ onRetry }: { onRetry: () => void }) {
  const d = useLanguage().t.dashboard;
  return (
    <DeliverySection>
      <FormAlert message={d.deliveriesInvalid} />
      <button
        type="button"
        onClick={onRetry}
        className={`${secondaryButton} w-full`}
      >
        {d.retry}
      </button>
    </DeliverySection>
  );
}

function DeliverySection({ children }: { children: ReactNode }) {
  const { t } = useLanguage();
  const titleId = useId();
  return (
    <section
      aria-labelledby={titleId}
      className={`border-t border-stone-200 pt-4 ${stack}`}
    >
      <h3 id={titleId} className="font-semibold">
        {t.dashboard.deliveriesTitle}
      </h3>
      {children}
    </section>
  );
}

function Deliveries(props: SlotDeliveriesOptions) {
  const { t } = useLanguage();
  const d = t.dashboard;
  const pausedId = useId();
  const detailsId = useId();
  const [expanded, setExpanded] = useState(false);
  const { items, loading, error, retrying, expired, restart } =
    useSlotDeliveries(props);
  const unavailable = error === "deliveriesUnavailable";
  const hasItems = items !== null && items.length > 0;

  function statusText(): string | null {
    if (hasItems) return summarize(items, d);
    if (unavailable) return d.deliveriesUnavailable;
    if (items) return d.deliveriesEmpty;
    return loading ? d.deliveriesLoading : null;
  }

  return (
    <DeliverySection>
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
      <FormAlert message={error && !unavailable && d[error]} />
      {error && !unavailable && !retrying && (
        <button
          type="button"
          onClick={() => restart()}
          className={`${secondaryButton} w-full`}
        >
          {d.retry}
        </button>
      )}
      <div aria-live="polite">
        {expired && (
          <p id={pausedId} className={infoBox}>
            {d.deliveriesPaused}
          </p>
        )}
      </div>
      {/* After a failure, the button above already reads again, without a new window. */}
      {expired && !error && (
        <button
          type="button"
          aria-describedby={pausedId}
          onClick={() => restart(true)}
          className={`${secondaryButton} w-full`}
        >
          {d.refresh}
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
    </DeliverySection>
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
        {items.map((item, index) => (
          // The id is not checked: it could be missing or repeated.
          <DeliveryLine key={`${item.id}-${index}`} item={item} now={now} />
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
  const { label, tone } = status ? STATUSES[status] : UNKNOWN_STATUS;
  const knownChannel = channel === "SMS" || channel === "EMAIL";
  const dated =
    typeof updatedAt === "string" && !Number.isNaN(Date.parse(updatedAt));

  return (
    <li className="flex items-start gap-3 py-3">
      <ChannelIcon channel={channel} />
      <div className="min-w-0 flex-1">
        <div className="flex items-start justify-between gap-3">
          <p className="min-w-0 font-semibold wrap-anywhere">
            {knownChannel && (
              <span className="sr-only">{d[CHANNEL_BADGES[channel]]} </span>
            )}
            {recipient.displayName ? (
              <span>{recipient.displayName}</span>
            ) : (
              <span className="font-normal text-stone-600">
                {d.removedPerson}
              </span>
            )}
          </p>
          <Badge tone={tone} label={d[label]} />
        </div>
        <div className="mt-1 flex flex-wrap justify-between gap-x-3 text-sm text-stone-700">
          <span className="min-w-0 wrap-anywhere">
            {recipient.maskedContact}
          </span>
          {dated ? (
            <time dateTime={updatedAt}>
              {formatTimeAgo(updatedAt, now, lang) ?? d.deliveryJustNow}
            </time>
          ) : (
            <span>—</span>
          )}
        </div>
        {status === "FAILED" && (
          <p className="mt-1.5 text-sm text-stone-700">{d.deliveryFailedHint}</p>
        )}
      </div>
    </li>
  );
}

/** Empty for an unknown channel, to keep the lines aligned. */
function ChannelIcon({ channel }: Pick<DeliveryItem, "channel">) {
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
      {channel === "SMS" && <path d="M4 5h16v11H10l-4 4v-4H4zM8 10.5h8" />}
      {channel === "EMAIL" && <path d="M3 6h18v12H3zM3 7l9 6.5L21 7" />}
    </svg>
  );
}
