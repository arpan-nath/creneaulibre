"use client";

import { useEffect, useEffectEvent, useState } from "react";
import { useLanguage } from "@/i18n/LanguageProvider";
import { ApiError, isRateLimited, listSlotOffers } from "@/lib/api";
import { formatDateTime } from "@/lib/datetime";
import type { OfferStatus, SlotOfferDto } from "@/types/api";
import { FormAlert } from "../fields";
import { secondaryButton } from "../styles";
import { ShareLink } from "./ShareLink";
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
  session: { clinicId },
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
    if (isRateLimited(error)) return "errorRateLimited";
    return error instanceof ApiError && error.status === 404
      ? "offersNotFound"
      : "offersFailed";
  });

  useEffect(() => {
    const controller = new AbortController();
    const { signal } = controller;
    listSlotOffers(clinicId, slotId, signal).then(
      (offers) => {
        if (!signal.aborted) setResult({ request, offers, error: null });
      },
      (error: unknown) => {
        if (signal.aborted) return;
        const message = toMessage(error);
        // Une relecture ratée n'efface pas les offres déjà affichées.
        setResult((current) => ({
          request,
          offers: current?.offers ?? [],
          error: message,
        }));
      },
    );
    return () => controller.abort();
  }, [clinicId, slotId, request]);

  const error = loading ? null : result.error;

  return (
    <div className="mt-3 border-t border-stone-200 pt-3">
      <p role="status" className="text-sm text-stone-700">
        {loading && d.offersLoading}
        {!loading && !error && result.offers.length === 0 && d.offersEmpty}
      </p>
      <FormAlert message={error && d[error]} />
      {/* Les offres connues restent affichées pendant une relecture ou après
          son échec. */}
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

function claimPath(token: string): string {
  return `/claim/${encodeURIComponent(token)}`;
}

/**
 * Lien absolu à partager : claimUrl s'il est exploitable, sinon un lien
 * construit avec le token. Le type suit le contrat, mais la valeur vient du
 * réseau : elle peut manquer ou être invalide.
 */
function resolveClaimUrl(
  { claimUrl, token }: { claimUrl?: string | null; token: string },
  origin: string,
): string {
  const value = typeof claimUrl === "string" ? claimUrl.trim() : "";
  const relative = value.startsWith("/claim/");
  // Exclut les autres schémas (javascript:) et les URL du type //hote.
  if (relative || /^https?:\/\//i.test(value)) {
    try {
      const url = new URL(value, origin);
      // Un chemin relatif peut sortir de /claim/ (..) ou n'avoir aucun token.
      if (!relative || /^\/claim\/./.test(url.pathname)) return url.href;
    } catch {
      // URL malformée : repli ci-dessous.
    }
  }
  return `${origin}${claimPath(token)}`;
}

function OfferItem({ offer }: { offer: SlotOfferDto }) {
  const { t, lang } = useLanguage();
  const d = t.dashboard;
  const status = STATUSES[offer.status];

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
      {/* Le lien ne sert que tant que l'offre peut être acceptée. */}
      {offer.status === "PENDING" && (
        <ShareLink
          path={claimPath(offer.token)}
          resolve={(origin) => resolveClaimUrl(offer, origin)}
          target={offer.patientName}
          label={d.offerLink}
        />
      )}
    </li>
  );
}
