"use client";

import { useEffect, useRef, useState, type ReactNode } from "react";
import { useLanguage } from "@/i18n/LanguageProvider";
import {
  ApiError,
  claimOffer,
  getOfferCalendarIcsUrl,
  getPublicOffer,
  isRateLimited,
  isServiceBusy,
} from "@/lib/api";
import { googleCalendarUrl } from "@/lib/calendar";
import { formatCadCents } from "@/lib/currency";
import {
  formatAppointmentLength,
  formatDateTime,
  formatDay,
  formatDuration,
  formatTime,
  formatZonedTime,
} from "@/lib/datetime";
import { useRemainingSeconds } from "@/lib/useRemainingSeconds";
import type { ClaimOfferResponse, PublicOfferResponse } from "@/types/api";
import { fill, withClinicName } from "./dashboard/shared";
import { usePublishClinicName } from "./PatientClinicProvider";
import { StatusPanel } from "./StatusPanel";
import {
  noticeBox,
  primaryButton,
  secondaryButton,
  skeleton,
  textLink,
} from "./styles";

/** Failures with a message of their own, whatever the request. */
type KnownCause = "errorRateLimited" | "errorBusy";

type ClaimState =
  | { kind: "loading" }
  | {
      kind: "ready";
      offer: PublicOfferResponse;
      /**
       * Why the last attempt did not go through. unconfirmed: its outcome was
       * unclear. errorRateLimited: refused before being processed (429).
       * errorBusy: the API was overloaded. After a claim, the offer was read
       * again since.
       */
      notice?: "unconfirmed" | KnownCause;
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
  | { kind: "loadError"; cause?: KnownCause }
  /** Unknown outcome: retrying reads the offer before claiming again. */
  | { kind: "claimError"; offer: PublicOfferResponse; cause?: KnownCause };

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

function toKnownCause(error: unknown): KnownCause | undefined {
  if (isRateLimited(error)) return "errorRateLimited";
  if (isServiceBusy(error)) return "errorBusy";
  return undefined;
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
  const { t, lang } = useLanguage();
  const [state, setState] = useState<ClaimState>({ kind: "loading" });
  const [attempt, setAttempt] = useState(0);
  /** Kept in the states that do not carry the offer. */
  const [clinicName, setClinicName] = useState<string | null>(null);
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
        if (isStale()) return;
        setClinicName(offer.clinicName);
        setState(fromOffer(offer));
      },
      (error: unknown) => {
        if (isStale()) return;
        const cause = toKnownCause(error);
        setState((current) =>
          // Next reruns effects when showing the page again: a rate limit or an
          // overload must not hide an offer that is already displayed.
          cause && current.kind === "ready"
            ? { ...current, notice: cause }
            : fromError(error, { kind: "loadError", cause }),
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
    let busy = false;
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
      // Does not prove that nothing was claimed: the offer is read again.
      busy = isServiceBusy(error);
    }
    await reconcile(offer, busy);
  }

  /**
   * Relit l'offre pour connaître l'issue réelle. Le verrou doit être pris.
   * busy: the claim was answered SERVICE_BUSY, which explains any failure left.
   */
  async function reconcile(offer: PublicOfferResponse, busy = false) {
    const claimCause = busy ? "errorBusy" : undefined;
    let next: ClaimState = { kind: "claimError", offer, cause: claimCause };
    try {
      const current = fromOffer(await getPublicOffer(token));
      if (current.kind === "ready") {
        next = { ...current, notice: claimCause ?? "unconfirmed" };
      } else if (current.kind !== "loadError") next = current;
    } catch (error) {
      // Outcome still unknown: claim nothing, offer to try again.
      const cause = claimCause ?? toKnownCause(error);
      next = { kind: "claimError", offer, cause };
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

  // A missing or unreadable offer must not keep showing a name from an earlier read.
  usePublishClinicName(
    view.kind === "loading" ||
      view.kind === "notFound" ||
      view.kind === "loadError"
      ? null
      : clinicName,
  );

  switch (view.kind) {
    case "loading":
      return <ClaimLoading />;

    case "ready":
    case "claiming": {
      const { offer } = view;
      const claiming = view.kind === "claiming";
      return (
        <ClaimShell
          actions={
            <>
              {/* Always there to be announced; cancels its gap while empty. */}
              <div role="alert" className="empty:-mb-3">
                {view.kind === "ready" && view.notice && (
                  <p className="rounded-xl border border-rose-200 bg-rose-50 p-3 text-[0.9375rem] text-rose-800">
                    {t.claim[view.notice]}
                  </p>
                )}
              </div>
              <div className="flex flex-wrap items-baseline justify-between gap-x-3">
                <p className="text-[0.9375rem] text-stone-700">
                  {t.claim.firstCome}
                </p>
                {remaining !== null && remaining > 0 && (
                  // Silent on purpose: once the offer runs out, the expired
                  // screen takes the focus and is announced.
                  <p
                    role="timer"
                    aria-live="off"
                    aria-label={t.claim.countdownLabel}
                    className="text-[1.0625rem] font-bold tabular-nums"
                  >
                    {formatDuration(remaining)}
                  </p>
                )}
              </div>
              <button
                type="button"
                disabled={claiming}
                onClick={() => claim(offer)}
                className={`${primaryButton} min-h-14 w-full text-lg`}
              >
                {claiming ? t.claim.submitting : t.claim.submit}
              </button>
              <p role="status" className="sr-only">
                {claiming ? t.claim.submitting : ""}
              </p>
              <p className="text-[0.9375rem] leading-snug text-stone-700">
                {t.claim.ignore}
              </p>
            </>
          }
        >
          <h1 className={titleText}>{t.claim.title}</h1>
          <SlotSummary offer={offer} />
        </ClaimShell>
      );
    }

    case "confirmed": {
      const offer = view.claim
        ? { ...view.offer, ...pickClaim(view.claim) }
        : view.offer;
      return (
        <ClaimShell actions={<CalendarActions token={token} offer={offer} />}>
          <ResultTitle confirmed>{t.claim.confirmedTitle}</ResultTitle>
          <SlotSummary offer={offer} confirmed />
          <ClinicContact offer={offer} />
        </ClaimShell>
      );
    }

    case "taken":
      return (
        <StillWaiting title={t.claim.takenTitle} text={t.claim.takenText} />
      );

    case "expired":
      return (
        <StillWaiting title={t.claim.expiredTitle} text={t.claim.expiredText} />
      );

    case "ineligible":
      // Never says that the rank is kept: this registration is over.
      return (
        <ClaimShell>
          <ResultTitle>{t.claim.ineligibleTitle}</ResultTitle>
          <div className="mt-7 rounded-2xl bg-stone-100 p-5 text-stone-800">
            <p>{t.claim.ineligibleText}</p>
            <p className="mt-3 font-semibold break-words">
              {withClinicName(
                t.claim.ineligibleContactNamed,
                t.claim.ineligibleContact,
                clinicName,
              )}
            </p>
          </div>
        </ClaimShell>
      );

    case "notFound":
      return (
        <ClaimShell>
          <StatusPanel
            tone="notFound"
            title={t.claim.notFoundTitle}
            text={t.claim.notFoundText}
          />
        </ClaimShell>
      );

    case "loadError":
    case "claimError":
      return (
        <ClaimShell
          actions={
            <button
              type="button"
              onClick={() =>
                view.kind === "loadError" ? retryLoad() : retryClaim(view.offer)
              }
              className={`${primaryButton} min-h-14 w-full text-lg`}
            >
              {t.claim.retry}
            </button>
          }
        >
          <StatusPanel
            tone="error"
            title={t.claim.errorTitle}
            text={
              view.cause
                ? t.claim[view.cause]
                : view.kind === "loadError"
                  ? t.claim.errorLoadText
                  : t.claim.errorClaimText
            }
          >
            {view.kind === "claimError" && (
              <>
                <SlotSummary offer={view.offer} />
                <p className={`${noticeBox} mt-5`}>
                  {t.claim.expires}{" "}
                  <strong>{formatDateTime(view.offer.expiresAt, lang)}</strong>
                </p>
              </>
            )}
          </StatusPanel>
        </ClaimShell>
      );
  }
}

/**
 * La réponse du POST fait foi pour la clinique et le début du rendez-vous.
 * Contact details missing from it must not erase those of the offer.
 */
function pickClaim(claim: ClaimOfferResponse): Partial<PublicOfferResponse> {
  const { clinicName, startsAt, clinicAddress, clinicPhone } = claim;
  return {
    clinicName,
    startsAt,
    ...(clinicAddress?.trim() && { clinicAddress }),
    ...(clinicPhone?.trim() && { clinicPhone }),
  };
}

const titleText =
  "text-3xl leading-[1.15] font-bold tracking-tight text-balance break-words";

/**
 * Fills the screen below the header (4rem and its border) on a phone, which
 * puts the actions at the bottom of the screen and the footer below the fold.
 * A centred card on wider screens.
 */
function ClaimShell({
  actions,
  children,
}: {
  /** Always visible, unless the screen is too short to spare the room. */
  actions?: ReactNode;
  children: ReactNode;
}) {
  return (
    <div className="mx-auto flex min-h-[calc(100svh-4rem-1px)] w-full max-w-lg flex-col bg-surface sm:my-14 sm:min-h-0 sm:rounded-2xl sm:border sm:border-stone-200/90 sm:shadow-card">
      <div className="flex-1 px-5 pt-7 pb-5 sm:px-7">{children}</div>
      {actions && (
        <div className="sticky bottom-0 flex flex-col gap-3 border-t border-stone-200 bg-surface px-5 pt-4 pb-5 sm:rounded-b-2xl sm:px-7 [@media(max-height:30rem)]:static">
          {actions}
        </div>
      )}
    </div>
  );
}

/** Outcome of the offer. Takes the focus, so that it is announced. */
function ResultTitle({
  confirmed = false,
  children,
}: {
  confirmed?: boolean;
  children: string;
}) {
  const ref = useRef<HTMLHeadingElement>(null);

  useEffect(() => {
    ref.current?.focus();
  }, []);

  return (
    <h1
      ref={ref}
      tabIndex={-1}
      className={`${titleText} flex items-center gap-3 outline-none`}
    >
      {confirmed && (
        <svg
          aria-hidden="true"
          viewBox="0 0 32 32"
          className="size-9.5 shrink-0"
        >
          <circle cx="16" cy="16" r="16" className="fill-brand" />
          <path
            d="m9 16.5 5 5 9-11"
            fill="none"
            stroke="#fff"
            strokeWidth="3.5"
            strokeLinecap="round"
            strokeLinejoin="round"
          />
        </svg>
      )}
      {children}
    </h1>
  );
}

/**
 * The slot is gone. The waitlist entry status is unknown here (a cancelled
 * entry also expires its pending offers), so the card speaks conditionally.
 */
function StillWaiting({ title, text }: { title: string; text: string }) {
  const { t } = useLanguage();
  return (
    <ClaimShell
      actions={
        <p className="text-[0.9375rem] text-stone-700">{t.claim.nothingToDo}</p>
      }
    >
      <ResultTitle>{title}</ResultTitle>
      <p className="mt-3 text-[1.0625rem] text-stone-700">{text}</p>
      <div className="mt-7 rounded-2xl bg-mist p-5 text-teal-900">
        <h2 className="text-xl leading-tight font-bold tracking-tight">
          {t.claim.stillWaitingTitle}
        </h2>
        <p className="mt-2">{t.claim.stillWaitingText}</p>
      </div>
    </ClaimShell>
  );
}

export function ClaimLoading() {
  const { t } = useLanguage();
  return (
    <ClaimShell>
      <p role="status" className="font-medium text-stone-700">
        {t.claim.loading}
      </p>
      <div aria-hidden="true" className="mt-5">
        <div className={`${skeleton} h-9 w-3/4`} />
        <div className={`${skeleton} mt-5 h-40`} />
        <div className={`${skeleton} mt-5 h-6 w-2/3`} />
        <div className={`${skeleton} mt-2 h-5 w-1/2`} />
      </div>
    </ClaimShell>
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
    <>
      <a
        href={getOfferCalendarIcsUrl(token)}
        download
        className={`${primaryButton} min-h-14 w-full text-lg`}
      >
        {t.claim.addToCalendar}
      </a>
      {googleUrl && (
        <a
          href={googleUrl}
          target="_blank"
          rel="noopener noreferrer"
          className={`${secondaryButton} min-h-12 w-full text-base!`}
        >
          {/* A single flex item: the button gap would split the text. */}
          <span>
            {t.claim.openGoogleCalendar}
            <span className="sr-only"> ({t.claim.newTab})</span>
          </span>
        </a>
      )}
    </>
  );
}

/** When, what and with whom: the facts to check, then to remember. */
function SlotSummary({
  offer,
  confirmed = false,
}: {
  offer: PublicOfferResponse;
  confirmed?: boolean;
}) {
  const { t, lang } = useLanguage();
  const practitioner = offer.practitionerName?.trim();
  const facts = [
    formatAppointmentLength(offer.startsAt, offer.endsAt),
    typeof offer.priceCents === "number"
      ? formatCadCents(offer.priceCents, lang)
      : null,
  ].filter(Boolean);

  return (
    <>
      <div
        className={`mt-5 rounded-2xl p-5 ${confirmed ? "bg-brand-strong text-white" : "bg-mist text-teal-900"}`}
      >
        <p className="text-xl leading-snug font-semibold first-letter:uppercase">
          {formatDay(offer.startsAt, lang)}
        </p>
        <p className="mt-0.5 text-6xl leading-[1.05] font-bold tracking-[-0.045em] tabular-nums">
          {formatTime(offer.startsAt, lang)}
        </p>
        <p className="mt-1.5">
          {fill(t.claim.until, { time: formatZonedTime(offer.endsAt, lang) })}
        </p>
      </div>
      <div className="mt-5 break-words">
        <p className="text-[1.1875rem] leading-snug font-bold tracking-tight">
          {offer.serviceName}
        </p>
        {practitioner && (
          <p className="mt-0.5 text-stone-700">
            {fill(t.claim.practitioner, { name: practitioner })}
          </p>
        )}
        {facts.length > 0 && (
          <p className="mt-0.5 text-stone-700">{facts.join(" · ")}</p>
        )}
      </div>
    </>
  );
}

/** Each contact detail is left out when the clinic gave none. */
function ClinicContact({ offer }: { offer: PublicOfferResponse }) {
  const address = offer.clinicAddress?.trim();
  const phone = offer.clinicPhone?.trim();
  const phoneUrl = phone && telUrl(phone);

  return (
    <div className="mt-5 border-t border-stone-200 pt-4 break-words">
      <p className="font-semibold">{offer.clinicName}</p>
      {address && (
        <p className="mt-0.5 whitespace-pre-line text-stone-700">{address}</p>
      )}
      {phone &&
        (phoneUrl ? (
          <a
            href={phoneUrl}
            // Keeps the link clear of the action bar when it takes the focus.
            className={`${textLink} inline-flex min-h-11 scroll-mb-48 items-center`}
          >
            {phone}
          </a>
        ) : (
          <p className="text-stone-700">{phone}</p>
        ))}
    </div>
  );
}

/** Null without any digit. An extension is left out: it cannot be dialled. */
function telUrl(phone: string): string | null {
  const main = /^\D*\d[^a-z#/;,]*/i.exec(phone)?.[0];
  if (!main) return null;
  const digits = main.replace(/\D/g, "");
  return `tel:${/^\D*\+/.test(main) ? "+" : ""}${digits}`;
}
