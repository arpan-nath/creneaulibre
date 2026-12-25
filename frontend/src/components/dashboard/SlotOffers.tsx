"use client";

import { useEffect, useEffectEvent, useId, useState } from "react";
import { useLanguage } from "@/i18n/LanguageProvider";
import { ApiError, listSlotOffers } from "@/lib/api";
import { formatDateTime } from "@/lib/datetime";
import type { OfferStatus, SlotOfferDto } from "@/types/api";
import { FormAlert } from "../fields";
import { secondaryButton } from "../styles";
import {
  Badge,
  CHANNELS,
  fill,
  isAuthError,
  isForbidden,
  type BadgeTone,
  type MessageKey,
  type PanelProps,
} from "./shared";

const STATUSES: Record<OfferStatus, { label: MessageKey; tone: BadgeTone }> = {
  PENDING: { label: "offerPending", tone: "warning" },
  CLAIMED: { label: "offerClaimed", tone: "success" },
  EXPIRED: { label: "offerExpired", tone: "muted" },
  SUPERSEDED: { label: "offerSuperseded", tone: "neutral" },
};

interface Result {
  /** Lecture à laquelle ce résultat répond. */
  request: string;
  offers: SlotOfferDto[];
  error: MessageKey | null;
}

interface SlotOffersProps extends Pick<PanelProps, "session" | "onError"> {
  slotId: number;
  /** Change quand les offres doivent être relues. */
  version: number;
}

/** Offres d'un créneau, lues à l'affichage du composant. */
export function SlotOffers({
  session: { token, clinicId },
  slotId,
  version,
  onError,
}: SlotOffersProps) {
  const { t } = useLanguage();
  const d = t.dashboard;
  const [attempt, setAttempt] = useState(0);
  const [result, setResult] = useState<Result | null>(null);
  const request = `${version}-${attempt}`;
  const loading = result?.request !== request;

  /**
   * onError relit le tableau de bord après un échec incertain, donc aussi ces
   * offres : l'appeler ici pour une panne réseau créerait une boucle.
   */
  const toMessage = useEffectEvent((error: unknown): MessageKey => {
    if (isAuthError(error) || isForbidden(error)) return onError(error);
    return error instanceof ApiError && error.status === 404
      ? "offersNotFound"
      : "offersFailed";
  });

  useEffect(() => {
    const controller = new AbortController();
    const { signal } = controller;
    listSlotOffers(token, clinicId, slotId, signal).then(
      (offers) => {
        if (!signal.aborted) setResult({ request, offers, error: null });
      },
      (error: unknown) => {
        if (signal.aborted) return;
        setResult({ request, offers: [], error: toMessage(error) });
      },
    );
    return () => controller.abort();
  }, [token, clinicId, slotId, request]);

  const error = loading ? null : result.error;

  return (
    <div className="mt-3 border-t border-stone-200 pt-3">
      <p role="status" className="text-sm text-stone-700">
        {loading && d.offersLoading}
        {!loading && !error && result.offers.length === 0 && d.offersEmpty}
      </p>
      <FormAlert message={error && d[error]} />
      {/* Pendant une relecture, les offres déjà connues restent affichées. */}
      {result && result.offers.length > 0 && (
        <ul className="divide-y divide-stone-200">
          {result.offers.map((offer) => (
            <OfferItem key={offer.id} offer={offer} />
          ))}
        </ul>
      )}
      <button
        type="button"
        disabled={loading}
        onClick={() => setAttempt((current) => current + 1)}
        className={`${secondaryButton} mt-3 w-full sm:w-auto`}
      >
        {error ? d.retry : d.offersRefresh}
      </button>
    </div>
  );
}

const COPIED_MS = 4_000;

type CopyState = "idle" | "copied" | { failedLink: string };

function OfferItem({ offer }: { offer: SlotOfferDto }) {
  const { t, lang } = useLanguage();
  const d = t.dashboard;
  const linkId = useId();
  const [copy, setCopy] = useState<CopyState>("idle");
  const status = STATUSES[offer.status];
  const path = `/claim/${encodeURIComponent(offer.token)}`;

  useEffect(() => {
    if (copy !== "copied") return;
    const timer = setTimeout(() => setCopy("idle"), COPIED_MS);
    return () => clearTimeout(timer);
  }, [copy]);

  async function copyLink() {
    const link = `${window.location.origin}${path}`;
    // Vide l'annonce pour qu'une seconde copie soit annoncée elle aussi.
    setCopy("idle");
    try {
      // navigator.clipboard est absent hors HTTPS : l'accès lève une exception.
      await navigator.clipboard.writeText(link);
      setCopy("copied");
    } catch {
      setCopy({ failedLink: link });
    }
  }

  return (
    <li className="py-3">
      <div className="flex items-start justify-between gap-3">
        <p className="min-w-0 font-semibold break-words">{offer.patientName}</p>
        <Badge tone={status.tone} label={d[status.label]} />
      </div>
      <p className="mt-1 text-sm text-stone-700">
        {fill(d.channelSummary, { channel: d[CHANNELS[offer.notifyChannel]] })}
      </p>
      <p className="mt-1 text-sm text-stone-700 tabular-nums">
        {fill(d.offerSentAt, { date: formatDateTime(offer.sentAt, lang) })}
      </p>
      <p className="mt-1 text-sm text-stone-700 tabular-nums">
        {fill(d.offerExpiresAt, {
          date: formatDateTime(offer.expiresAt, lang),
        })}
      </p>
      <div className="mt-3 flex flex-col gap-2 sm:flex-row sm:flex-wrap sm:items-center">
        <button
          type="button"
          aria-label={`${d.copyLink}, ${offer.patientName}`}
          onClick={copyLink}
          className={secondaryButton}
        >
          {d.copyLink}
        </button>
        <a
          href={path}
          target="_blank"
          rel="noopener noreferrer"
          aria-label={`${d.openLink}, ${offer.patientName} (${d.newTab})`}
          className={secondaryButton}
        >
          {d.openLink}
          <span aria-hidden="true" className="ml-1.5">
            ↗
          </span>
        </a>
        <p role="status" className="text-sm font-semibold text-emerald-800">
          {copy === "copied" && d.copied}
        </p>
      </div>
      <div role="alert">
        {typeof copy === "object" && (
          <p className="mt-3 text-sm text-red-800">{d.copyFailed}</p>
        )}
      </div>
      {typeof copy === "object" && (
        <>
          <label htmlFor={linkId} className="mt-2 block text-sm font-medium">
            {d.offerLink}
          </label>
          <textarea
            id={linkId}
            readOnly
            rows={5}
            value={copy.failedLink}
            onFocus={(event) => event.currentTarget.select()}
            className="mt-1 block w-full min-w-0 resize-none rounded-lg border border-stone-500 bg-white p-2 text-base break-all"
          />
        </>
      )}
    </li>
  );
}
