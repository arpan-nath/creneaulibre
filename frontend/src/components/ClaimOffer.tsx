"use client";

import { useEffect, useRef, useState, type ReactNode } from "react";
import { useLanguage } from "@/i18n/LanguageProvider";
import { ApiError, claimOffer, getPublicOffer } from "@/lib/api";
import {
  formatDate,
  formatDateTime,
  formatTimeRange,
} from "@/lib/datetime";
import type { ClaimOfferResponse, PublicOfferResponse } from "@/types/api";
import { StatusPanel } from "./StatusPanel";
import { card, primaryButton } from "./styles";

type ClaimState =
  | { kind: "loading" }
  | {
      kind: "ready";
      offer: PublicOfferResponse;
      /** Une tentative a échoué sans que son issue soit certaine. */
      unconfirmed?: boolean;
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
  | { kind: "loadError" }
  | { kind: "claimError"; offer: PublicOfferResponse };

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
 * Seuls 404 et 410 sont des refus certains. Tout autre échec, 409 compris,
 * peut suivre une réclamation réussie dont la réponse s'est perdue.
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
        if (!isStale()) {
          setState(fromError(error, { kind: "loadError" }));
        }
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
      if (isDefiniteRefusal(error)) {
        setState(fromError(error, { kind: "claimError", offer }));
        return;
      }
      if (isIneligible(error)) {
        await settleIneligible();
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
      if (current.kind === "ready") next = { ...current, unconfirmed: true };
      else if (current.kind !== "loadError") next = current;
    } catch {
      // Issue toujours inconnue : ne rien affirmer, proposer de réessayer.
    }
    if (next.kind === "ready" || next.kind === "claimError") {
      claimStartedRef.current = false;
    }
    setState(next);
  }

  /**
   * Refus définitif : le verrou reste pris et rien n'invite à réessayer. Seul
   * un GET CLAIMED l'emporte, car une tentative précédente a pu réussir.
   */
  async function settleIneligible() {
    let next: ClaimState = { kind: "ineligible" };
    try {
      const current = fromOffer(await getPublicOffer(token));
      if (current.kind === "confirmed") next = current;
    } catch {
      // Relecture impossible : le refus du POST reste valable.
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

  switch (state.kind) {
    case "loading":
      return <ClaimLoading />;

    case "ready":
    case "claiming": {
      const { offer } = state;
      const claiming = state.kind === "claiming";
      return (
        <ClaimCard>
          <h1 className="text-2xl font-bold tracking-tight text-balance">
            {t.claim.title}
          </h1>
          <p className="mt-2 text-stone-700">{t.claim.intro}</p>
          <OfferDetails offer={offer} showExpiry />
          <div role="alert">
            {state.kind === "ready" && state.unconfirmed && (
              <p className="mt-6 rounded-lg border border-red-200 bg-red-50 p-3 text-red-800">
                {t.claim.unconfirmed}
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

    case "confirmed":
      return (
        <ClaimCard>
          <StatusPanel
            tone="success"
            title={t.claim.confirmedTitle}
            text={t.claim.confirmedText}
          >
            <OfferDetails
              offer={
                state.claim
                  ? { ...state.offer, ...pickClaim(state.claim) }
                  : state.offer
              }
            />
          </StatusPanel>
        </ClaimCard>
      );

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
              state.kind === "loadError"
                ? t.claim.errorLoadText
                : t.claim.errorClaimText
            }
          >
            <button
              type="button"
              onClick={() =>
                state.kind === "loadError" ? retryLoad() : retryClaim(state.offer)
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
    <div className="mx-auto max-w-lg px-4 py-8 sm:py-14">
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
        <div className="h-7 w-3/4 rounded bg-stone-200" />
        <div className="h-5 w-full rounded bg-stone-200" />
        <div className="h-5 w-5/6 rounded bg-stone-200" />
        <div className="h-5 w-2/3 rounded bg-stone-200" />
        <div className="h-12 w-full rounded-lg bg-stone-200" />
      </div>
    </ClaimCard>
  );
}

function OfferDetails({
  offer,
  showExpiry = false,
}: {
  offer: PublicOfferResponse;
  showExpiry?: boolean;
}) {
  const { t, lang } = useLanguage();
  const rows = [
    { label: t.claim.date, value: formatDate(offer.startsAt, lang) },
    {
      label: t.claim.time,
      value: formatTimeRange(offer.startsAt, offer.endsAt, lang),
    },
    { label: t.claim.clinic, value: offer.clinicName },
    { label: t.claim.service, value: offer.serviceName },
    { label: t.claim.practitioner, value: offer.practitionerName },
  ];

  return (
    <>
      <dl className="mt-6 divide-y divide-stone-200 border-y border-stone-200">
        {rows.map(({ label, value }) => (
          <div key={label} className="flex gap-4 py-3">
            <dt className="w-24 shrink-0 text-stone-600">{label}</dt>
            <dd className="min-w-0 font-semibold break-words">{value}</dd>
          </div>
        ))}
      </dl>
      {showExpiry && (
        <p className="mt-4 rounded-lg bg-amber-50 p-3 text-sm text-amber-900">
          {t.claim.expires}{" "}
          <strong>{formatDateTime(offer.expiresAt, lang)}</strong>
        </p>
      )}
    </>
  );
}
