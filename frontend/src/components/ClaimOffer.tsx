"use client";

import { useEffect, useRef, useState, type ReactNode } from "react";
import { useLanguage } from "@/i18n/LanguageProvider";
import {
  ApiError,
  claimOffer,
  getOfferCalendarIcsUrl,
  getPublicOffer,
  isRateLimited,
} from "@/lib/api";
import { googleCalendarUrl } from "@/lib/calendar";
import {
  formatDate,
  formatDateTime,
  formatDuration,
  formatTimeRange,
} from "@/lib/datetime";
import { useRemainingSeconds } from "@/lib/useRemainingSeconds";
import type { ClaimOfferResponse, PublicOfferResponse } from "@/types/api";
import { fill } from "./dashboard/shared";
import { StatusPanel } from "./StatusPanel";
import {
  card,
  narrowShell,
  noticeBox,
  primaryButton,
  textLink,
} from "./styles";

type ClaimState =
  | { kind: "loading" }
  | {
      kind: "ready";
      offer: PublicOfferResponse;
      /**
       * Why the last attempt did not go through. unconfirmed: its outcome was
       * unclear. errorRateLimited: refused before being processed (429).
       */
      notice?: "unconfirmed" | "errorRateLimited";
    }
  | { kind: "claiming"; offer: PublicOfferResponse }
  | {
      kind: "confirmed";
      offer: PublicOfferResponse;
      /** Absent si la confirmation vient du GET et non du POST. */
      claim?: ClaimOfferResponse;
    }
  | { kind: "taken" }
  | { kind: "expired" }
  /** L'inscription du patient est annulée ou a déjà servi : refus définitif. */
  | { kind: "ineligible" }
  | { kind: "notFound" }
  | { kind: "loadError"; rateLimited?: boolean }
  /** Unknown outcome: retrying reads the offer before claiming again. */
  | { kind: "claimError"; offer: PublicOfferResponse; rateLimited?: boolean };

/**
 * Le token est propre à un patient : CLAIMED signifie que ce patient a obtenu
 * le créneau, SUPERSEDED qu'un autre l'a pris.
 */
function fromOffer(offer: PublicOfferResponse): ClaimState {
  switch (offer.status) {
    case "PENDING":
      return { kind: "ready", offer };
    case "CLAIMED":
      return { kind: "confirmed", offer };
    case "SUPERSEDED":
      return { kind: "taken" };
    case "EXPIRED":
      return { kind: "expired" };
    default:
      return { kind: "loadError" };
  }
}

function fromError(error: unknown, fallback: ClaimState): ClaimState {
  if (error instanceof ApiError) {
    if (error.status === 404) return { kind: "notFound" };
    if (error.status === 409) return { kind: "taken" };
    if (error.status === 410) return { kind: "expired" };
  }
  return fallback;
}

/**
 * 404 et 410 sont des refus certains, comme le 409 reconnu par isIneligible.
 * Tout autre échec, SLOT_ALREADY_CLAIMED compris, peut suivre une réclamation
 * réussie dont la réponse s'est perdue.
 */
function isDefiniteRefusal(error: unknown): boolean {
  return (
    error instanceof ApiError && (error.status === 404 || error.status === 410)
  );
}

/** 409 propre à ce patient, à distinguer d'un créneau pris par un autre. */
function isIneligible(error: unknown): boolean {
  return (
    error instanceof ApiError &&
    error.status === 409 &&
    error.code === "WAITLIST_ENTRY_INELIGIBLE"
  );
}

export function ClaimOffer({ token }: { token: string }) {
  const { t } = useLanguage();
  const [state, setState] = useState<ClaimState>({ kind: "loading" });
  const [attempt, setAttempt] = useState(0);
  /** Verrou synchrone : deux clics peuvent précéder le rendu suivant. */
  const claimStartedRef = useRef(false);
  const remaining = useRemainingSeconds(
    state.kind === "ready" || state.kind === "claiming"
      ? state.offer.expiresAt
      : null,
  );

  useEffect(() => {
    // Next peut masquer puis réafficher la page en relançant les effets : ne
    // pas remplacer le résultat d'une réclamation par un nouveau GET.
    if (claimStartedRef.current) return;

    const controller = new AbortController();
    // Une réponse tardive ne doit pas écraser une réclamation commencée.
    const isStale = () => controller.signal.aborted || claimStartedRef.current;
    getPublicOffer(token, controller.signal).then(
      (offer) => {
        if (!isStale()) setState(fromOffer(offer));
      },
      (error: unknown) => {
        if (isStale()) return;
        const rateLimited = isRateLimited(error);
        setState((current) =>
          // Next reruns effects when showing the page again: a rate limit must
          // not hide an offer that is already displayed.
          rateLimited && current.kind === "ready"
            ? { ...current, notice: "errorRateLimited" }
            : fromError(error, { kind: "loadError", rateLimited }),
        );
      },
    );
    return () => controller.abort();
  }, [token, attempt]);

  function retryLoad() {
    setState({ kind: "loading" });
    setAttempt((current) => current + 1);
  }

  async function claim(offer: PublicOfferResponse) {
    if (claimStartedRef.current) return;
    claimStartedRef.current = true;
    setState({ kind: "claiming", offer });
    try {
      const result = await claimOffer(token);
      if (result?.status === "CLAIMED") {
        setState({ kind: "confirmed", offer, claim: result });
        return;
      }
    } catch (error) {
      if (isRateLimited(error)) {
        // Nothing was processed: the offer still stands and can be claimed.
        claimStartedRef.current = false;
        setState({ kind: "ready", offer, notice: "errorRateLimited" });
        return;
      }
      if (isDefiniteRefusal(error)) {
        setState(fromError(error, { kind: "claimError", offer }));
        return;
      }
      if (isIneligible(error)) {
        // Refus définitif : le verrou reste pris et rien n'invite à réessayer.
        setState({ kind: "ineligible" });
        return;
      }
    }
    await reconcile(offer);
  }

  /** Relit l'offre pour connaître l'issue réelle. Le verrou doit être pris. */
  async function reconcile(offer: PublicOfferResponse) {
    let next: ClaimState = { kind: "claimError", offer };
    try {
      const current = fromOffer(await getPublicOffer(token));
      if (current.kind === "ready") next = { ...current, notice: "unconfirmed" };
      else if (current.kind !== "loadError") next = current;
    } catch (error) {
      // Outcome still unknown: claim nothing, offer to try again.
      next = { kind: "claimError", offer, rateLimited: isRateLimited(error) };
    }
    if (next.kind === "ready" || next.kind === "claimError") {
      claimStartedRef.current = false;
    }
    setState(next);
  }

  /** Vérifie d'abord l'issue : le POST n'est renvoyé que si l'offre est libre. */
  function retryClaim(offer: PublicOfferResponse) {
    if (claimStartedRef.current) return;
    claimStartedRef.current = true;
    setState({ kind: "claiming", offer });
    void reconcile(offer);
  }

  // Expiry is derived, never stored: only an offer waiting for an answer can
  // run out. A claim or a check in flight ("claiming") decides its own outcome,
  // and if it leads back to "ready" too late, the offer shows as expired.
  const view: ClaimState =
    state.kind === "ready" && remaining === 0 ? { kind: "expired" } : state;

  switch (view.kind) {
    case "loading":
      return <ClaimLoading />;

    case "ready":
    case "claiming": {
      const { offer } = view;
      const claiming = view.kind === "claiming";
      return (
        <ClaimCard>
          <p className="font-semibold break-words text-teal-800">
            {offer.clinicName}
          </p>
          <h1 className="mt-1 text-3xl leading-tight font-bold tracking-tight text-balance">
            {t.claim.title}
          </h1>
          <p className="mt-2 text-stone-700">{t.claim.intro}</p>
          <OfferDetails offer={offer} showExpiry remaining={remaining} />
          <div role="alert">
            {view.kind === "ready" && view.notice && (
              <p className="mt-6 rounded-xl border border-rose-200 bg-rose-50 p-3 text-rose-800">
                {t.claim[view.notice]}
              </p>
            )}
          </div>
          <button
            type="button"
            disabled={claiming}
            onClick={() => claim(offer)}
            className={`${primaryButton} mt-6 w-full text-lg`}
          >
            {claiming ? t.claim.submitting : t.claim.submit}
          </button>
          <p role="status" className="sr-only">
            {claiming ? t.claim.submitting : ""}
          </p>
        </ClaimCard>
      );
    }

    case "confirmed": {
      const offer = view.claim
        ? { ...view.offer, ...pickClaim(view.claim) }
        : view.offer;
      return (
        <ClaimCard>
          <StatusPanel
            tone="success"
            title={t.claim.confirmedTitle}
            text={t.claim.confirmedText}
          >
            <OfferDetails offer={offer} />
            <CalendarActions token={token} offer={offer} />
          </StatusPanel>
        </ClaimCard>
      );
    }

    case "taken":
      return (
        <ClaimCard>
          <StatusPanel
            tone="taken"
            title={t.claim.takenTitle}
            text={t.claim.takenText}
          />
        </ClaimCard>
      );

    case "expired":
      return (
        <ClaimCard>
          <StatusPanel
            tone="expired"
            title={t.claim.expiredTitle}
            text={t.claim.expiredText}
          />
        </ClaimCard>
      );

    case "ineligible":
      return (
        <ClaimCard>
          <StatusPanel
            tone="taken"
            title={t.claim.ineligibleTitle}
            text={t.claim.ineligibleText}
          />
        </ClaimCard>
      );

    case "notFound":
      return (
        <ClaimCard>
          <StatusPanel
            tone="notFound"
            title={t.claim.notFoundTitle}
            text={t.claim.notFoundText}
          />
        </ClaimCard>
      );

    case "loadError":
    case "claimError":
      return (
        <ClaimCard>
          <StatusPanel
            tone="error"
            title={t.claim.errorTitle}
            text={
              view.rateLimited
                ? t.claim.errorRateLimited
                : view.kind === "loadError"
                  ? t.claim.errorLoadText
                  : t.claim.errorClaimText
            }
          >
            {view.kind === "claimError" && (
              <OfferDetails offer={view.offer} showExpiry />
            )}
            <button
              type="button"
              onClick={() =>
                view.kind === "loadError" ? retryLoad() : retryClaim(view.offer)
              }
              className={`${primaryButton} mt-6 w-full`}
            >
              {t.claim.retry}
            </button>
          </StatusPanel>
        </ClaimCard>
      );
  }
}

/** La réponse du POST fait foi pour la clinique et le début du rendez-vous. */
function pickClaim({ clinicName, startsAt }: ClaimOfferResponse) {
  return { clinicName, startsAt };
}

function ClaimCard({ children }: { children: ReactNode }) {
  return (
    <div className={narrowShell}>
      <div className={card}>{children}</div>
    </div>
  );
}

export function ClaimLoading() {
  const { t } = useLanguage();
  return (
    <ClaimCard>
      <p role="status" className="font-medium text-stone-700">
        {t.claim.loading}
      </p>
      <div
        aria-hidden="true"
        className="mt-6 space-y-4 motion-safe:animate-pulse"
      >
        <div className="h-9 w-3/4 rounded-lg bg-stone-200" />
        <div className="h-5 w-full rounded bg-stone-200" />
        <div className="h-5 w-5/6 rounded bg-stone-200" />
        <div className="h-5 w-2/3 rounded bg-stone-200" />
        <div className="h-12 w-full rounded-xl bg-stone-200" />
      </div>
    </ClaimCard>
  );
}

function CalendarActions({
  token,
  offer,
}: {
  token: string;
  offer: PublicOfferResponse;
}) {
  const { t } = useLanguage();
  const names = {
    service: offer.serviceName,
    clinic: offer.clinicName,
    practitioner: offer.practitionerName,
  };
  const googleUrl = googleCalendarUrl({
    title: fill(t.claim.calendarTitle, names),
    details: fill(t.claim.calendarDetails, names),
    startsAt: offer.startsAt,
    endsAt: offer.endsAt,
  });

  return (
    <div className="mt-6 text-center">
      <a
        href={getOfferCalendarIcsUrl(token)}
        download
        className={`${primaryButton} w-full`}
      >
        {t.claim.addToCalendar}
      </a>
      {googleUrl && (
        <a
          href={googleUrl}
          target="_blank"
          rel="noopener noreferrer"
          className={`${textLink} mt-2 inline-flex min-h-11 items-center text-sm`}
        >
          {t.claim.openGoogleCalendar}
          <span className="sr-only"> ({t.claim.newTab})</span>
        </a>
      )}
    </div>
  );
}

function OfferDetails({
  offer,
  showExpiry = false,
  remaining = null,
}: {
  offer: PublicOfferResponse;
  showExpiry?: boolean;
  /** Seconds left. No countdown when it is unknown or over. */
  remaining?: number | null;
}) {
  const { t, lang } = useLanguage();
  const rows = [
    { label: t.claim.clinic, value: offer.clinicName },
    { label: t.claim.service, value: offer.serviceName },
    { label: t.claim.practitioner, value: offer.practitionerName },
  ];

  return (
    <>
      {/* The two facts to check before claiming, and to remember afterwards. */}
      <dl className="mt-5 rounded-xl border border-teal-800/20 bg-teal-50 p-4 text-teal-950">
        <dt className="sr-only">{t.claim.date}</dt>
        <dd className="text-xl leading-snug font-bold tracking-tight first-letter:uppercase">
          {formatDate(offer.startsAt, lang)}
        </dd>
        <dt className="sr-only">{t.claim.time}</dt>
        <dd className="mt-1 text-lg font-semibold tabular-nums">
          {formatTimeRange(offer.startsAt, offer.endsAt, lang)}
        </dd>
      </dl>
      <dl className="mt-2 divide-y divide-stone-200 border-b border-stone-200">
        {rows.map(({ label, value }) => (
          <div key={label} className="flex gap-4 py-3">
            <dt className="w-24 shrink-0 text-stone-600">{label}</dt>
            <dd className="min-w-0 font-semibold break-words">{value}</dd>
          </div>
        ))}
      </dl>
      {showExpiry && (
        <div className={`${noticeBox} mt-4 tabular-nums`}>
          <p>
            {t.claim.expires}{" "}
            <strong>{formatDateTime(offer.expiresAt, lang)}</strong>
          </p>
          {remaining !== null && remaining > 0 && (
            // Silent on purpose: once the offer runs out, the expired panel
            // takes the focus and is announced.
            <p
              role="timer"
              aria-live="off"
              aria-label={t.claim.countdownLabel}
              className="mt-1 text-base"
            >
              {t.claim.countdown}{" "}
              <strong>{formatDuration(remaining)}</strong>
            </p>
          )}
        </div>
      )}
    </>
  );
}
