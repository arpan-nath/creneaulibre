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
  | { kind: "ready"; offer: PublicOfferResponse }
  | { kind: "claiming"; offer: PublicOfferResponse }
  | {
      kind: "confirmed";
      offer: PublicOfferResponse;
      claim: ClaimOfferResponse;
    }
  /** alreadyClaimed : le GET indique que cette offre même a été réclamée. */
  | { kind: "taken"; alreadyClaimed: boolean }
  | { kind: "expired" }
  | { kind: "notFound" }
  | { kind: "loadError" }
  | { kind: "claimError"; offer: PublicOfferResponse };

function fromOffer(offer: PublicOfferResponse): ClaimState {
  switch (offer.status) {
    case "PENDING":
      return { kind: "ready", offer };
    case "CLAIMED":
      return { kind: "taken", alreadyClaimed: true };
    case "EXPIRED":
    case "SUPERSEDED":
      return { kind: "expired" };
    default:
      return { kind: "loadError" };
  }
}

function fromError(error: unknown, fallback: ClaimState): ClaimState {
  if (error instanceof ApiError) {
    if (error.status === 404) return { kind: "notFound" };
    if (error.status === 409) return { kind: "taken", alreadyClaimed: false };
    if (error.status === 410) return { kind: "expired" };
  }
  return fallback;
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
    getPublicOffer(token, controller.signal).then(
      (offer) => {
        if (!controller.signal.aborted) setState(fromOffer(offer));
      },
      (error: unknown) => {
        if (!controller.signal.aborted) {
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
      setState({ kind: "confirmed", offer, claim: result });
    } catch (error) {
      const next = fromError(error, { kind: "claimError", offer });
      if (next.kind === "claimError") claimStartedRef.current = false;
      setState(next);
    }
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
            <OfferDetails offer={{ ...state.offer, ...pickClaim(state.claim) }} />
          </StatusPanel>
        </ClaimCard>
      );

    case "taken":
      return (
        <ClaimCard>
          <StatusPanel
            tone="taken"
            title={t.claim.takenTitle}
            text={
              state.alreadyClaimed
                ? t.claim.alreadyClaimedText
                : t.claim.takenText
            }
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
                state.kind === "loadError" ? retryLoad() : claim(state.offer)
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
