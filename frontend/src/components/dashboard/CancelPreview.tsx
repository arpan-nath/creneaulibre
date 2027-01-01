"use client";

import { useEffect, useEffectEvent, useState } from "react";
import { useLanguage } from "@/i18n/LanguageProvider";
import { getCancelPreview, isRateLimited, isServiceBusy } from "@/lib/api";
import type { CancelPreviewResponse, SlotDto } from "@/types/api";
import { FormAlert } from "../fields";
import { dangerButton, infoBox, secondaryButton } from "../styles";
import {
  Badge,
  CHANNEL_BADGES,
  fill,
  isAuthError,
  stack,
  type MessageKey,
  type PanelProps,
} from "./shared";
import { SlotSummary } from "./SlotSummary";

interface CancelPreviewProps extends Pick<PanelProps, "session" | "onError"> {
  slot: SlotDto;
  serviceName: string;
  pending: boolean;
  /** Failure of the cancellation itself. */
  error: MessageKey | null;
  onConfirm: () => void;
  onKeep: () => void;
}

/** Who a cancellation will notify, then its confirmation. */
export function CancelPreview({
  session: { clinicId },
  slot,
  serviceName,
  pending,
  error,
  onError,
  onConfirm,
  onKeep,
}: CancelPreviewProps) {
  const { t } = useLanguage();
  const d = t.dashboard;
  const [attempt, setAttempt] = useState(0);
  const [preview, setPreview] = useState<CancelPreviewResponse | null>(null);
  const [loadError, setLoadError] = useState<MessageKey | null>(null);

  /**
   * Like SlotOffers: onError would read everything again on a network failure.
   * The preview only informs: apart from an ended session, no failure may read
   * as if the cancellation itself were refused.
   */
  const toMessage = useEffectEvent((cause: unknown): MessageKey => {
    if (isAuthError(cause)) return onError(cause);
    // The plain message: this is a read, so there is nothing to check.
    if (isServiceBusy(cause)) return "errorBusy";
    return isRateLimited(cause) ? "errorRateLimited" : "previewFailed";
  });

  useEffect(() => {
    const controller = new AbortController();
    const { signal } = controller;
    getCancelPreview(clinicId, slot.id, signal).then(
      (next) => {
        if (!signal.aborted) setPreview(next);
      },
      (cause: unknown) => {
        if (!signal.aborted) setLoadError(toMessage(cause));
      },
    );
    return () => controller.abort();
  }, [clinicId, slot.id, attempt]);

  // Someone else may have cancelled it in the meantime.
  const cancellable = slot.status === "BOOKED";

  return (
    <div className={stack}>
      <div className="rounded-xl bg-stone-100 p-4">
        <SlotSummary slot={slot} serviceName={serviceName} />
      </div>
      {cancellable && (
        <>
          <p role="status" className="text-sm text-stone-700">
            {!preview && !loadError && d.previewLoading}
          </p>
          <FormAlert message={loadError && d[loadError]} />
          {loadError && (
            <button
              type="button"
              disabled={pending}
              onClick={() => {
                setLoadError(null);
                setAttempt((current) => current + 1);
              }}
              className={`${secondaryButton} w-full`}
            >
              {d.retry}
            </button>
          )}
          {preview && <Recipients preview={preview} />}
        </>
      )}
      <FormAlert message={error && d[error]} />
      <div className="flex flex-col gap-2">
        {cancellable && (preview || loadError) && (
          <button
            type="button"
            disabled={pending}
            onClick={onConfirm}
            className={`${dangerButton} min-h-12`}
          >
            {pending
              ? d.cancelling
              : preview
                ? confirmLabel(d, countOf(preview))
                : d.cancelAnyway}
          </button>
        )}
        {cancellable && (
          <button
            type="button"
            disabled={pending}
            onClick={onKeep}
            className={`${secondaryButton} min-h-12`}
          >
            {d.cancelKeep}
          </button>
        )}
      </div>
    </div>
  );
}

const countOf = ({ totalEligible, recipients }: CancelPreviewResponse) =>
  Math.max(totalEligible, recipients.length);

function confirmLabel(
  d: Record<"cancelOnly" | "cancelNotifyOne" | "cancelNotifyMany", string>,
  count: number,
): string {
  if (count === 0) return d.cancelOnly;
  return count === 1 ? d.cancelNotifyOne : fill(d.cancelNotifyMany, { count });
}

function Recipients({ preview }: { preview: CancelPreviewResponse }) {
  const { t } = useLanguage();
  const d = t.dashboard;
  const count = countOf(preview);
  if (count === 0) return <p className={infoBox}>{d.previewNone}</p>;

  return (
    <section aria-labelledby="cancel-preview-title">
      <h3 id="cancel-preview-title" className="font-semibold">
        {d.previewTitle}
      </h3>
      <p className="mt-1 text-sm text-stone-700">
        {count === 1 ? d.previewOne : fill(d.previewMany, { count })}{" "}
        {count > 1 && d.previewFirst}
      </p>
      <ul className="mt-2 divide-y divide-stone-200">
        {preview.recipients.map(({ waitlistEntryId, patientName, channel }) => (
          <li
            key={waitlistEntryId}
            className="flex items-center justify-between gap-3 py-2.5"
          >
            <span className="min-w-0 font-medium break-words">
              {patientName}
            </span>
            <Badge tone="muted" label={d[CHANNEL_BADGES[channel]]} />
          </li>
        ))}
      </ul>
      {count > preview.waveSize && (
        <p className={`${infoBox} mt-2`}>
          {fill(d.previewWave, { wave: preview.waveSize })}
        </p>
      )}
    </section>
  );
}
