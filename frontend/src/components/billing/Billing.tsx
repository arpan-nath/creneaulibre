"use client";

import { useSearchParams } from "next/navigation";
import { useCallback, useEffect, useRef, useState } from "react";
import type { Dictionary } from "@/i18n/dictionaries";
import { useLanguage } from "@/i18n/LanguageProvider";
import {
  ApiError,
  createBillingPortalSession,
  createCheckoutSession,
  getBilling,
  isRateLimited,
} from "@/lib/api";
import { formatDate } from "@/lib/datetime";
import {
  expireSession,
  refreshSession,
  type AuthenticatedState,
} from "@/lib/session";
import { useTrialDaysLeft } from "@/lib/subscription";
import { toHttpUrl } from "@/lib/validation";
import type {
  BillingStatusDto,
  PaidPlan,
  SubscriptionPlan,
} from "@/types/api";
import { SubPageHeader } from "../dashboard/DashboardNav";
import {
  Badge,
  fill,
  isAuthError,
  isForbidden,
  type BadgeTone,
} from "../dashboard/shared";
import { FormAlert, FormStatus } from "../fields";
import { LoadingCard, RequireSession } from "../RequireSession";
import { card, primaryButton, secondaryButton } from "../styles";

/** Keys rather than texts, so that messages follow a language change. */
type MessageKey = keyof Dictionary["billing"];

/** The Stripe page being opened. */
type Destination = PaidPlan | "PORTAL";

const PLAN_NAMES: Record<SubscriptionPlan, MessageKey> = {
  TRIAL: "planTrial",
  SOLO: "planSolo",
  CLINIC: "planClinic",
};

const PAID_PLANS: readonly { id: PaidPlan; price: MessageKey }[] = [
  { id: "SOLO", price: "priceSolo" },
  { id: "CLINIC", price: "priceClinic" },
];

const noticeStyle =
  "rounded-lg border border-amber-300 bg-amber-50 p-4 text-amber-950";

function toMessageKey(error: unknown, fallback: MessageKey): MessageKey {
  if (isForbidden(error)) return "errorForbidden";
  if (isRateLimited(error)) return "errorRateLimited";
  return fallback;
}

export function Billing() {
  const { t } = useLanguage();
  const checkout = useSearchParams().get("checkout");

  return (
    <RequireSession loadingLabel={t.billing.loading}>
      {(auth) => (
        <ClinicBilling
          key={auth.session.clinicId}
          auth={auth}
          checkout={checkout}
        />
      )}
    </RequireSession>
  );
}

export function BillingLoading() {
  const { t } = useLanguage();
  return (
    <div className="mx-auto max-w-5xl px-4 py-8 sm:py-12">
      <LoadingCard label={t.billing.loading} />
    </div>
  );
}

function ClinicBilling({
  auth: { session, epoch },
  checkout,
}: {
  auth: AuthenticatedState;
  checkout: string | null;
}) {
  const { clinicId } = session;
  /** STAFF only reads this page: the API refuses its Stripe requests (403). */
  const canManage = session.role === "OWNER";
  const { t } = useLanguage();
  const b = t.billing;
  const [billing, setBilling] = useState<BillingStatusDto | null>(null);
  const [status, setStatus] = useState<"loading" | "idle" | "failed">(
    "loading",
  );
  const [loadError, setLoadError] = useState<MessageKey>("loadFailed");
  /** Stripe is not set up, according to the last read or to a 503. */
  const [notConfigured, setNotConfigured] = useState(false);
  const loadRef = useRef<AbortController | null>(null);
  const stripe = useStripeRedirect({
    clinicId,
    epoch,
    enabled: canManage,
    onNotConfigured: () => setNotConfigured(true),
  });
  /**
   * A clinic with a running subscription (ACTIVE or PAST_DUE) cannot open a new
   * Checkout (409 SUBSCRIPTION_ALREADY_ACTIVE): plan changes go through the
   * Stripe Billing Portal instead, provided the clinic has a Stripe customer.
   */
  const plansUsePortal =
    billing !== null &&
    billing.hasCustomer &&
    (billing.status === "ACTIVE" || billing.status === "PAST_DUE");

  function choosePlan(plan: PaidPlan) {
    stripe.open(plansUsePortal ? "PORTAL" : plan, plan);
  }

  /** A new read replaces the previous one. */
  const load = useCallback(() => {
    loadRef.current?.abort();
    const controller = new AbortController();
    loadRef.current = controller;
    const { signal } = controller;
    getBilling(clinicId, signal).then(
      (next) => {
        if (signal.aborted) return;
        setBilling(next);
        setNotConfigured(next.stripeConfigured === false);
        setStatus("idle");
        // The dashboard alert relies on the session: keep it in step.
        void refreshSession();
      },
      (error: unknown) => {
        if (signal.aborted) return;
        if (isAuthError(error)) expireSession(epoch);
        else {
          setLoadError(toMessageKey(error, "loadFailed"));
          setStatus("failed");
        }
      },
    );
  }, [clinicId, epoch]);

  // Also reads again when Stripe sends the clinic back to this page.
  useEffect(() => {
    load();
    return () => loadRef.current?.abort();
  }, [load, checkout]);

  function refresh() {
    setStatus("loading");
    load();
  }

  const loading = status === "loading";
  const failure =
    billing && loadError === "loadFailed" ? "refreshFailed" : loadError;

  return (
    <div className="mx-auto max-w-5xl px-4 py-8 sm:py-12">
      <SubPageHeader page="billing" title={b.title} session={session}>
        {billing && (
          <button
            type="button"
            disabled={loading}
            onClick={refresh}
            className={secondaryButton}
          >
            {loading ? b.refreshing : b.refresh}
          </button>
        )}
      </SubPageHeader>

      <div className="space-y-6">
        {!canManage && <p className={noticeStyle}>{b.ownerOnly}</p>}
        {canManage && checkout === "success" && <FormStatus message={b.checkoutSuccess} />}
        {canManage && checkout === "cancel" && (
          <p role="status" className={noticeStyle}>
            {b.checkoutCancel}
          </p>
        )}

        {!billing && loading && <LoadingCard label={b.loading} />}

        {status === "failed" && (
          <div className={billing ? undefined : card}>
            <FormAlert message={b[failure]} />
            <button
              type="button"
              onClick={refresh}
              className={`${billing ? secondaryButton : primaryButton} mt-4 w-full sm:w-auto`}
            >
              {b.retry}
            </button>
          </div>
        )}

        {billing && (
          <>
            {canManage && notConfigured && (
              <p role="status" className={noticeStyle}>
                {b.notConfigured}
              </p>
            )}
            <FormAlert message={stripe.error && b[stripe.error]} />
            <div className="grid items-start gap-6 lg:grid-cols-2">
              <StatusCard
                billing={billing}
                opening={stripe.pending === "PORTAL"}
                disabled={notConfigured || stripe.pending !== null}
                onManage={canManage ? () => stripe.open("PORTAL") : null}
              />
              <ResultsCard billing={billing} />
            </div>
            {canManage && (
              <Plans
                billing={billing}
                pending={stripe.pending}
                disabled={notConfigured || stripe.pending !== null}
                onChoose={choosePlan}
                viaPortal={plansUsePortal}
              />
            )}
          </>
        )}
      </div>
    </div>
  );
}

/** Creates a Stripe session and leaves for it, one at a time. */
function useStripeRedirect({
  clinicId,
  epoch,
  enabled,
  onNotConfigured,
}: {
  clinicId: number;
  epoch: number;
  /** False when the user may not change the subscription. */
  enabled: boolean;
  onNotConfigured: () => void;
}) {
  const [pending, setPending] = useState<Destination | null>(null);
  const [error, setError] = useState<MessageKey | null>(null);
  /** Synchronous lock: two clicks can precede the next render. */
  const requestRef = useRef<AbortController | null>(null);

  useEffect(() => {
    function release() {
      requestRef.current?.abort();
      requestRef.current = null;
      setPending(null);
    }
    // The browser's Back button can restore this page as it was left.
    function handlePageShow(event: PageTransitionEvent) {
      if (event.persisted) release();
    }
    window.addEventListener("pageshow", handlePageShow);
    return () => {
      window.removeEventListener("pageshow", handlePageShow);
      // Leaving for another page: do not redirect to Stripe afterwards.
      release();
    };
  }, []);

  /**
   * `destination` is the Stripe page to open; `origin` is the button that asked
   * for it, so that a plan button opening the Portal still shows its progress.
   */
  async function open(destination: Destination, origin: Destination = destination) {
    if (!enabled || requestRef.current) return;
    const controller = new AbortController();
    requestRef.current = controller;
    const { signal } = controller;
    setPending(origin);
    setError(null);
    try {
      const url = toHttpUrl(
        destination === "PORTAL"
          ? (await createBillingPortalSession(clinicId, signal)).portalUrl
          : (await createCheckoutSession(clinicId, destination, signal))
              .checkoutUrl,
      );
      if (signal.aborted) return;
      if (url) {
        // Stay locked: the browser is leaving the page.
        window.location.assign(url);
        return;
      }
      setError("errorGeneric");
    } catch (cause) {
      if (signal.aborted) return;
      if (isAuthError(cause)) expireSession(epoch);
      else if (
        cause instanceof ApiError &&
        cause.code === "BILLING_NOT_CONFIGURED"
      ) {
        onNotConfigured();
      } else setError(toStripeError(cause, destination));
    }
    requestRef.current = null;
    setPending(null);
  }

  return { pending, error, open };
}

function toStripeError(error: unknown, destination: Destination): MessageKey {
  if (error instanceof ApiError) {
    if (error.status === 0) return "errorNetwork";
    if (error.status === 400 && destination === "PORTAL") {
      return "errorNoCustomer";
    }
    if (error.code === "SUBSCRIPTION_ALREADY_ACTIVE") {
      return "errorAlreadySubscribed";
    }
  }
  return toMessageKey(error, "errorGeneric");
}

function useStatusText({ status, trialEndsAt }: BillingStatusDto): {
  tone: BadgeTone;
  label: string;
  text: string;
} {
  const { t } = useLanguage();
  const b = t.billing;
  const daysLeft = useTrialDaysLeft(trialEndsAt);

  switch (status) {
    case "ACTIVE":
      return { tone: "success", label: b.statusActive, text: b.activeText };
    case "PAST_DUE":
      return { tone: "warning", label: b.statusPastDue, text: b.pastDueText };
    case "CANCELED":
      return { tone: "muted", label: b.statusCanceled, text: b.canceledText };
    case "TRIALING":
      if (daysLeft === 0) {
        return {
          tone: "warning",
          label: b.statusTrialOver,
          text: b.trialOverText,
        };
      }
      return {
        tone: "neutral",
        label: b.statusTrialing,
        text: fill(daysLeft === 1 ? b.trialDaysOne : b.trialDaysMany, {
          count: daysLeft,
        }),
      };
  }
}

function StatusCard({
  billing,
  opening,
  disabled,
  onManage,
}: {
  billing: BillingStatusDto;
  opening: boolean;
  disabled: boolean;
  /** null when the user may not manage the subscription. */
  onManage: (() => void) | null;
}) {
  const { t, lang } = useLanguage();
  const b = t.billing;
  const { tone, label, text } = useStatusText(billing);
  const { status, trialEndsAt, currentPeriodEnd } = billing;
  const rows = [
    { label: b.currentPlan, value: b[PLAN_NAMES[billing.plan]] },
    {
      label: b.trialEnd,
      value:
        status === "TRIALING" && trialEndsAt && formatDate(trialEndsAt, lang),
    },
    {
      label: b.periodEnd,
      value: currentPeriodEnd && formatDate(currentPeriodEnd, lang),
    },
  ];

  return (
    <section aria-labelledby="billing-status-title" className={card}>
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h2 id="billing-status-title" className="text-xl font-bold">
          {b.statusTitle}
        </h2>
        <Badge tone={tone} label={label} />
      </div>
      <p className="mt-3 text-stone-700">{text}</p>
      <dl className="mt-5 divide-y divide-stone-200 border-y border-stone-200">
        {rows.map(
          (row) =>
            row.value && (
              <div key={row.label} className="flex gap-4 py-3">
                <dt className="w-32 shrink-0 text-stone-600">{row.label}</dt>
                <dd className="min-w-0 font-semibold break-words">
                  {row.value}
                </dd>
              </div>
            ),
        )}
      </dl>
      {billing.hasCustomer && onManage && (
        <button
          type="button"
          disabled={disabled}
          onClick={onManage}
          className={`${secondaryButton} mt-5 w-full sm:w-auto`}
        >
          {opening ? b.redirecting : b.manage}
        </button>
      )}
    </section>
  );
}

function ResultsCard({ billing }: { billing: BillingStatusDto }) {
  const { t } = useLanguage();
  const b = t.billing;
  const results = [
    { label: b.filledSlots, value: billing.filledSlotsThisMonth },
    { label: b.activeWaitlist, value: billing.activeWaitlistCount },
  ];

  return (
    <section aria-labelledby="billing-results-title" className={card}>
      <h2 id="billing-results-title" className="text-xl font-bold">
        {b.roiTitle}
      </h2>
      <dl className="mt-5 grid grid-cols-2 gap-4">
        {results.map(({ label, value }) => (
          <div
            key={label}
            className="flex flex-col-reverse justify-end rounded-xl bg-stone-100 p-4"
          >
            <dt className="mt-1 text-sm text-stone-700">{label}</dt>
            <dd className="text-3xl font-bold text-teal-800 tabular-nums">
              {value}
            </dd>
          </div>
        ))}
      </dl>
    </section>
  );
}

function Plans({
  billing,
  pending,
  disabled,
  onChoose,
  viaPortal,
}: {
  billing: BillingStatusDto;
  pending: Destination | null;
  disabled: boolean;
  onChoose: (plan: PaidPlan) => void;
  /** Plan buttons open the Billing Portal (running subscription). */
  viaPortal: boolean;
}) {
  const { t } = useLanguage();
  const b = t.billing;
  const activePlan = billing.status === "ACTIVE" ? billing.plan : null;

  function actionLabel(plan: PaidPlan): string {
    if (plan === pending) return b.redirecting;
    if (activePlan === "SOLO") return b.upgrade;
    if (activePlan === "CLINIC") return b.downgrade;
    // PAST_DUE: the Portal is where the payment method is updated.
    if (viaPortal) return b.managePlan;
    return b.subscribe;
  }

  return (
    <section aria-labelledby="billing-plans-title">
      <h2 id="billing-plans-title" className="mb-4 text-xl font-bold">
        {b.plansTitle}
      </h2>
      <ul className="grid gap-4 sm:grid-cols-2">
        {PAID_PLANS.map(({ id, price }) => {
          const current = activePlan === id;
          const name = b[PLAN_NAMES[id]];
          const label = actionLabel(id);
          return (
            <li
              key={id}
              className={`${card} flex flex-col ${current ? "border-teal-800" : ""}`}
            >
              <div className="flex flex-wrap items-center justify-between gap-3">
                <h3 className="text-lg font-bold">{name}</h3>
                {current && <Badge tone="success" label={b.current} />}
              </div>
              <p className="mt-2 text-2xl font-bold tabular-nums">{b[price]}</p>
              {!current && (
                <button
                  type="button"
                  disabled={disabled}
                  aria-label={`${label}, ${name}`}
                  onClick={() => onChoose(id)}
                  className={`${primaryButton} mt-5 w-full`}
                >
                  {label}
                </button>
              )}
            </li>
          );
        })}
      </ul>
    </section>
  );
}
