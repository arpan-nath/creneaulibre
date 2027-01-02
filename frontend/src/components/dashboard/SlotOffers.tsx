"use client";

import { useEffect, useEffectEvent, useRef, useState } from "react";
import { useLanguage } from "@/i18n/LanguageProvider";
import {
  ApiError,
  busyDelayMs,
  isRateLimited,
  isServiceBusy,
  listSlotOffers,
} from "@/lib/api";
import { formatDateTime, formatDuration } from "@/lib/datetime";
import { useOfferPolling } from "@/lib/useOfferPolling";
import { useRemainingSeconds } from "@/lib/useRemainingSeconds";
import type { OfferStatus, SlotDto, SlotOfferDto } from "@/types/api";
import { FormAlert } from "../fields";
import { secondaryButton } from "../styles";
import { DeliveryStatus } from "./DeliveryStatus";
import { ShareLink } from "./ShareLink";
import {
  Badge,
  CHANNEL_BADGES,
  fill,
  isAccessDenied,
  isAuthError,
  stack,
  type BadgeTone,
  type MessageKey,
  type PanelProps,
} from "./shared";
import { SlotSummary } from "./SlotSummary";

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
  /** The offers received last, or null until a read succeeds. */
  offersKey: string | null;
  /** How many times the offers received have changed. */
  changes: number;
}

/** Changes with the offers and their statuses, whatever their order. */
function toOffersKey(offers: SlotOfferDto[]): string {
  return offers
    .map(({ id, status }) => `${id}-${status}`)
    .sort()
    .join();
}

/**
 * Result of a successful read. The very first offers are not a change: their
 * deliveries are read at the same time.
 */
function toResult(
  known: Result | null,
  request: string,
  offers: SlotOfferDto[],
): Result {
  const offersKey = toOffersKey(offers);
  const changed = known !== null && known.offersKey !== offersKey;
  return {
    request,
    offers,
    error: null,
    offersKey,
    changes: (known?.changes ?? 0) + (changed ? 1 : 0),
  };
}

interface SlotOffersProps extends Pick<PanelProps, "session" | "onError"> {
  slot: SlotDto;
  serviceName: string;
  /** Change quand les offres doivent être relues. */
  version: number;
  /** A delayed read of the dashboard is coming: no polling until then. */
  paused: boolean;
}

/** Offers of a slot, read when shown, then regularly while one is active. */
export function SlotOffers({
  session: { clinicId },
  slot,
  serviceName,
  version,
  paused,
  onError,
}: SlotOffersProps) {
  const { t } = useLanguage();
  const d = t.dashboard;
  const [attempt, setAttempt] = useState(0);
  const [result, setResult] = useState<Result | null>(null);
  /** Read refused with a 401 or 403: polling waits for the next one. */
  const [deniedRequest, setDeniedRequest] = useState<string | null>(null);
  /** Order of the reads, so that a late answer never replaces a newer one. */
  const startedRef = useRef(0);
  const appliedRef = useRef(0);
  /** No polling before this time, asked by a busy API. */
  const busyUntilRef = useRef(0);
  // A slot that was just claimed or expired has changed its offers too.
  const request = `${slot.status}-${version}-${attempt}`;
  const loading = result?.request !== request;
  const offers = result?.offers ?? [];
  const pending = offers.filter(({ status }) => status === "PENDING");

  /**
   * onError relit le tableau de bord après un échec incertain, donc aussi ces
   * offres : l'appeler ici pour une panne réseau créerait une boucle.
   */
  const toMessage = useEffectEvent((error: unknown): MessageKey => {
    if (isAccessDenied(error)) return onError(error);
    if (isRateLimited(error)) return "errorRateLimited";
    if (isServiceBusy(error)) return "errorBusy";
    return error instanceof ApiError && error.status === 404
      ? "offersNotFound"
      : "offersFailed";
  });

  /** Last attempt, to tell a click on Réessayer from a version change. */
  const lastAttemptRef = useRef(attempt);
  useEffect(() => {
    const controller = new AbortController();
    const { signal } = controller;
    let timer: ReturnType<typeof setTimeout> | undefined;
    const byUser = lastAttemptRef.current !== attempt;
    lastAttemptRef.current = attempt;
    const begin = () => {
    const order = ++startedRef.current;
    listSlotOffers(clinicId, slot.id, signal).then(
      (next) => {
        if (signal.aborted || order < appliedRef.current) return;
        appliedRef.current = order;
        setResult((known) => toResult(known, request, next));
      },
      (error: unknown) => {
        if (signal.aborted || order < appliedRef.current) return;
        const message = toMessage(error);
        if (isAccessDenied(error)) setDeniedRequest(request);
        if (isServiceBusy(error) || isRateLimited(error)) {
          busyUntilRef.current = Date.now() + busyDelayMs(error);
        }
        // Une relecture ratée n'efface pas les offres déjà affichées.
        setResult((current) => ({
          request,
          offers: current?.offers ?? [],
          error: message,
          offersKey: current?.offersKey ?? null,
          changes: current?.changes ?? 0,
        }));
      },
    );
    };
    // A version change waits for a Retry-After still pending; the user does not.
    const wait = byUser ? 0 : busyUntilRef.current - Date.now();
    if (wait > 0) timer = setTimeout(begin, wait);
    else begin();
    return () => {
      clearTimeout(timer);
      controller.abort();
    };
  }, [clinicId, slot.id, request, attempt]);

  useOfferPolling(
    deniedRequest !== request &&
      (slot.status === "OPEN" || pending.length > 0),
    async (signal) => {
      if (paused || Date.now() < busyUntilRef.current) return;
      const order = ++startedRef.current;
      try {
        const next = await listSlotOffers(clinicId, slot.id, signal);
        if (signal.aborted || order < appliedRef.current) return;
        appliedRef.current = order;
        setResult((known) => toResult(known, request, next));
      } catch (error) {
        // Otherwise silent: the next poll is a new attempt.
        if (signal.aborted) return;
        if (isServiceBusy(error) || isRateLimited(error)) {
          busyUntilRef.current = Date.now() + busyDelayMs(error);
        }
        if (!isAccessDenied(error)) return;
        setDeniedRequest(request);
        if (isAuthError(error)) onError(error);
      }
    },
  );

  const error = loading ? null : result.error;
  // Quiet when reading again what is already on screen.
  const announceLoading = loading && (!result || result.error !== null);
  // The offers of a wave expire together: the last one ends the wait.
  const deadline = pending.reduce<string | null>(
    (latest, { expiresAt }) =>
      latest === null || Date.parse(expiresAt) > Date.parse(latest)
        ? expiresAt
        : latest,
    null,
  );

  return (
    <div className={stack}>
      <div className="rounded-xl bg-brand-strong p-4 text-white">
        {deadline && <Countdown deadline={deadline} />}
        <SlotSummary slot={slot} serviceName={serviceName} />
      </div>
      <p role="status" className="text-sm text-stone-700">
        {announceLoading && d.offersLoading}
        {!announceLoading && !error && offers.length === 0 && d.offersEmpty}
      </p>
      <FormAlert message={error && d[error]} />
      {error && (
        <button
          type="button"
          onClick={() => setAttempt((current) => current + 1)}
          className={`${secondaryButton} w-full`}
        >
          {d.retry}
        </button>
      )}
      {/* Les offres connues restent affichées pendant une relecture ou après
          son échec. */}
      {offers.length > 0 && (
        <section aria-labelledby="slot-offers-title">
          <h3 id="slot-offers-title" className="font-semibold">
            {d.offerRecipients}
          </h3>
          <ul className="divide-y divide-stone-200">
            {offers.map((offer) => (
              <OfferItem key={offer.id} offer={offer} />
            ))}
          </ul>
        </section>
      )}
      <DeliveryStatus
        key={slot.id}
        slotId={slot.id}
        // A new version reads the deliveries again, even while paused: a new
        // wave is known by its new ids, and starts a new window.
        version={`${slot.status}-${version}-${result?.changes ?? 0}`}
        paused={paused}
        onError={onError}
      />
    </div>
  );
}

function Countdown({ deadline }: { deadline: string }) {
  const { t } = useLanguage();
  const d = t.dashboard;
  const remaining = useRemainingSeconds(deadline);
  if (remaining === null) return null;
  return (
    <p role="timer" className="mb-3 border-b border-teal-700 pb-3">
      {remaining > 0 ? (
        <>
          <span className="block text-3xl font-bold tracking-tight tabular-nums">
            {formatDuration(remaining)}
          </span>
          <span className="text-sm text-white/90">{d.offerTimeLeft}</span>
        </>
      ) : (
        <span className="text-sm text-white/90">{d.offerExpiring}</span>
      )}
    </p>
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
        {offer.patientName ? (
          <p className="min-w-0 font-semibold break-words">{offer.patientName}</p>
        ) : (
          <p className="min-w-0 text-stone-600 break-words">
            {d.removedPerson}
          </p>
        )}
        <Badge tone={status.tone} label={d[status.label]} />
      </div>
      <p className="mt-1.5">
        <Badge tone="muted" label={d[CHANNEL_BADGES[offer.notifyChannel]]} />
      </p>
      <p className="mt-1.5 text-sm text-stone-700 tabular-nums">
        {fill(d.offerSentAt, { date: formatDateTime(offer.sentAt, lang) })}
      </p>
      {/* Le lien ne sert que tant que l'offre peut être acceptée. */}
      {offer.status === "PENDING" && (
        <ShareLink
          path={claimPath(offer.token)}
          resolve={(origin) => resolveClaimUrl(offer, origin)}
          target={offer.patientName}
          label={d.offerLink}
          canOpen={false}
        />
      )}
    </li>
  );
}
