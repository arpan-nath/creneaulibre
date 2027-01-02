"use client";

import {
  useCallback,
  useEffect,
  useLayoutEffect,
  useRef,
  useState,
} from "react";
import { useLanguage } from "@/i18n/LanguageProvider";
import {
  busyDelayMs,
  getServices,
  isRateLimited,
  isServiceBusy,
  listSlots,
  listWaitlist,
} from "@/lib/api";
import {
  expireSession,
  refreshSession,
  type AuthenticatedState,
} from "@/lib/session";
import { useDelayedCall } from "@/lib/useDelayedCall";
import { useOfferPolling } from "@/lib/useOfferPolling";
import type { ServiceDto, SlotDto, WaitlistEntryDto } from "@/types/api";
import { FormAlert } from "../fields";
import { LoadingCard, RequireSession } from "../RequireSession";
import { card, pageShell, primaryButton, secondaryButton } from "../styles";
import { PageHeader } from "./DashboardNav";
import { GettingStarted } from "./GettingStarted";
import { RoiBanner } from "./KpiCards";
import { useDashboardView } from "./navigation";
import { RefreshNotice } from "./RefreshNotice";
import { CounterPoster, PublicWaitlistLink } from "./PublicWaitlistLink";
import { ServicesPanel } from "./ServicesPanel";
import {
  isAccessDenied,
  isAuthError,
  isSubscriptionRequired,
  isUncertain,
  toLoadErrorKey,
  toMessageKey,
  type MessageKey,
} from "./shared";
import { SlotsPanel } from "./SlotsPanel";
import { SubscriptionAlert } from "./SubscriptionAlert";
import { useWaitlistQr } from "./useWaitlistQr";
import { countActive, useShareWaitlistCount } from "./WaitlistCount";
import { WaitlistPanel } from "./WaitlistPanel";

export function Dashboard() {
  const { t } = useLanguage();
  return (
    <RequireSession loadingLabel={t.dashboard.loading}>
      {(auth) => (
        // The key drops the previous clinic's data when the account changes.
        <ClinicDashboard key={auth.session.clinicId} auth={auth} />
      )}
    </RequireSession>
  );
}

export function DashboardLoading() {
  const { t } = useLanguage();
  return (
    <div className={pageShell}>
      <LoadingCard label={t.dashboard.loading} />
    </div>
  );
}

interface ClinicData {
  services: ServiceDto[];
  slots: SlotDto[];
  waitlist: WaitlistEntryDto[];
}

/** Remplace l'élément de même id, ou l'ajoute à la fin. */
function upsert<T extends { id: number }>(items: T[], item: T): T[] {
  return items.some(({ id }) => id === item.id)
    ? items.map((existing) => (existing.id === item.id ? item : existing))
    : [...items, item];
}

const countClaimed = (slots: SlotDto[]) =>
  slots.filter(({ status }) => status === "CLAIMED").length;

/** Read failures that deserve more than the generic message. */
const LOAD_ERRORS: readonly MessageKey[] = [
  "errorForbidden",
  "errorRateLimited",
  "errorBusy",
];

function ClinicDashboard({
  auth: { session, epoch },
}: {
  auth: AuthenticatedState;
}) {
  const { clinicId, clinicName, clinicSlug } = session;
  const { t } = useLanguage();
  const d = t.dashboard;
  const [data, setData] = useState<ClinicData | null>(null);
  const [status, setStatus] = useState<"loading" | "idle" | "failed">(
    "loading",
  );
  /** The read under way follows a SERVICE_BUSY: the lists may be outdated. */
  const [readOutdated, setReadOutdated] = useState(false);
  /** Specific cause of the last read failure, if known. */
  const [loadError, setLoadError] = useState<MessageKey | null>(null);
  /** The last read got a 401 or 403: no polling until one succeeds. */
  const [accessDenied, setAccessDenied] = useState(false);
  /** The API answered 402, whatever the session says. */
  const [paymentRequired, setPaymentRequired] = useState(false);
  /** Change quand les offres affichées doivent être relues. */
  const [offersVersion, setOffersVersion] = useState(0);
  /** Changes when the results at the top have to be read again. */
  const [resultsVersion, setResultsVersion] = useState(0);
  const qr = useWaitlistQr(clinicSlug);
  const view = useDashboardView();
  useShareWaitlistCount(clinicId, data && countActive(data.waitlist));
  const controllerRef = useRef<AbortController | null>(null);
  /** Nombre d'écritures réussies, pour écarter une lecture devenue ancienne. */
  const writesRef = useRef(0);
  /** No automatic read before this time, asked by a busy API. */
  const busyUntilRef = useRef(0);
  /** Returns the time left to wait, which an earlier answer may have set. */
  const holdReads = useCallback((error: unknown): number => {
    const now = Date.now();
    busyUntilRef.current = Math.max(
      busyUntilRef.current,
      now + busyDelayMs(error),
    );
    return busyUntilRef.current - now;
  }, []);
  /**
   * The one automatic read that follows a SERVICE_BUSY. If it gets the same
   * answer, it is not repeated: the retry button is left.
   */
  const {
    pending: refreshPending,
    schedule: scheduleRefresh,
    cancel: cancelRefresh,
  } = useDelayedCall(() => startRefresh(false));

  /**
   * Reads the three lists. A new read cancels the previous one.
   * retryIfBusy: read once more, later, if the API is overloaded.
   */
  const load = useCallback((retryIfBusy: boolean) => {
    controllerRef.current?.abort();
    const controller = new AbortController();
    controllerRef.current = controller;
    const { signal } = controller;

    async function fetchAll(): Promise<ClinicData> {
      const writes = writesRef.current;
      const [services, slots, waitlist] = await Promise.all([
        getServices(clinicId, signal),
        listSlots(clinicId, undefined, signal),
        listWaitlist(clinicId, signal),
      ]);
      // Une écriture a abouti pendant la lecture : celle-ci peut l'ignorer.
      if (writes !== writesRef.current) return fetchAll();
      return { services, slots, waitlist };
    }

    fetchAll().then(
      (next) => {
        if (signal.aborted) return;
        setData(next);
        setAccessDenied(false);
        setReadOutdated(false);
        setStatus("idle");
      },
      (error: unknown) => {
        if (signal.aborted) return;
        setReadOutdated(false);
        if (isAccessDenied(error)) setAccessDenied(true);
        if (isAuthError(error)) expireSession(epoch);
        else {
          const key = toLoadErrorKey(error);
          setLoadError(LOAD_ERRORS.includes(key) ? key : null);
          setStatus("failed");
          if (isServiceBusy(error) || isRateLimited(error)) {
            const delay = holdReads(error);
            if (retryIfBusy) scheduleRefresh(delay);
          }
        }
      },
    );
  }, [clinicId, epoch, holdReads, scheduleRefresh]);

  useEffect(() => {
    load(true);
    return () => controllerRef.current?.abort();
  }, [load]);

  // While a slot is on offer, patients change the lists by themselves.
  useOfferPolling(
    !accessDenied &&
      (data?.slots.some(({ status }) => status === "OPEN") ?? false),
    async (signal) => {
      // A full read is on its way.
      if (!data || status === "loading" || refreshPending) return;
      if (Date.now() < busyUntilRef.current) return;
      const read = controllerRef.current;
      const writes = writesRef.current;
      try {
        const [slots, waitlist] = await Promise.all([
          listSlots(clinicId, undefined, signal),
          listWaitlist(clinicId, signal),
        ]);
        // Superseded by a full read or by a write.
        if (
          signal.aborted ||
          read !== controllerRef.current ||
          writes !== writesRef.current
        ) {
          return;
        }
        setData((current) => current && { ...current, slots, waitlist });
        if (countClaimed(slots) !== countClaimed(data.slots)) reloadResults();
      } catch (error) {
        // Otherwise silent: the next poll is a new attempt.
        if (signal.aborted) return;
        if (isServiceBusy(error) || isRateLimited(error)) holdReads(error);
        if (!isAccessDenied(error)) return;
        // A full read started since then decides by itself.
        if (read === controllerRef.current) setAccessDenied(true);
        if (isAuthError(error)) expireSession(epoch);
      }
    },
  );

  // Next keeps the page mounted when leaving it, possibly to pay: rely on the
  // session again when coming back. The lists are then read again anyway.
  useLayoutEffect(
    () => () => {
      setPaymentRequired(false);
      cancelRefresh();
    },
    [cancelRefresh],
  );

  function reloadOffers() {
    setOffersVersion((current) => current + 1);
  }

  function reloadResults() {
    setResultsVersion((current) => current + 1);
  }

  /** Reads everything now, instead of any delayed read. */
  function startRefresh(retryIfBusy: boolean) {
    cancelRefresh();
    if (refreshPending) setReadOutdated(true);
    setStatus("loading");
    reloadOffers();
    reloadResults();
    load(retryIfBusy);
    void refreshSession();
  }

  /** After an action. Keeps the subscription alert, which it cannot disprove. */
  function refreshAfterAction() {
    startRefresh(true);
  }

  /** From the page itself: the only refresh that clears the subscription alert. */
  function refresh() {
    setPaymentRequired(false);
    startRefresh(true);
  }

  /**
   * From a drawer, which hides the page's own button and its progress. Keeps
   * the subscription alert, hidden too: the user may not have seen it.
   */
  function retryInDrawer() {
    setReadOutdated(true);
    startRefresh(true);
  }

  function handleError(error: unknown): MessageKey {
    if (isAuthError(error)) expireSession(epoch);
    else if (isSubscriptionRequired(error)) {
      setPaymentRequired(true);
      void refreshSession();
    } else if (isServiceBusy(error) || isRateLimited(error)) {
      // The action may have been processed: the lists will tell. They are read
      // again, but not at once. The action itself is never repeated.
      scheduleRefresh(holdReads(error));
    } else if (isUncertain(error)) {
      // An earlier answer may still ask to leave the API alone.
      const wait = busyUntilRef.current - Date.now();
      if (wait > 0) scheduleRefresh(wait);
      else refreshAfterAction();
    }
    return toMessageKey(error);
  }

  function save<K extends keyof ClinicData>(
    key: K,
    update: (items: ClinicData[K]) => ClinicData[K],
  ) {
    writesRef.current += 1;
    setData((current) => current && { ...current, [key]: update(current[key]) });
    // A new service changes none of the results.
    if (key !== "services") reloadResults();
  }

  const loading = status === "loading";
  /** Until the delayed read has answered, not only until it starts. */
  const listRefreshing =
    data !== null && (refreshPending || (loading && readOutdated));
  const shared = { session, onError: handleError };

  return (
    <>
      {/* Printing this page gives the counter poster alone. */}
      <div className={`${pageShell} ${clinicSlug ? "print:hidden" : ""}`}>
        <PageHeader title={t.nav[view]} session={session}>
          {data && (
            <button
              type="button"
              disabled={loading}
              onClick={refresh}
              className={secondaryButton}
            >
              {loading ? d.refreshing : d.refresh}
            </button>
          )}
        </PageHeader>

        <SubscriptionAlert session={session} paymentRequired={paymentRequired} />

        <div hidden={view === "qr"}>
          <RefreshNotice active={listRefreshing} />
          {!data && loading && view !== "schedule" && (
            <LoadingCard label={d.loading} />
          )}

          {!data && status === "failed" && (
            <div className={card}>
              <FormAlert message={d[loadError ?? "loadFailed"]} />
              <button
                type="button"
                onClick={refresh}
                className={`${primaryButton} mt-5 w-full sm:w-auto`}
              >
                {d.retry}
              </button>
            </div>
          )}

          {data && status === "failed" && (
            <div className="mb-6">
              <FormAlert message={d[loadError ?? "refreshFailed"]} />
              <button
                type="button"
                onClick={refresh}
                className={`${secondaryButton} mt-3`}
              >
                {d.retry}
              </button>
            </div>
          )}

          {/* Hidden views stay mounted to keep what was typed in them. */}
          <div hidden={view !== "schedule"} className="flex flex-col">
            {data && <GettingStarted {...data} />}
            {/* Where the schedule will be, so that the results stay put. */}
            {!data && loading && view === "schedule" && (
              <LoadingCard label={d.loading} />
            )}
            {data && (
              <SlotsPanel
                {...shared}
                shown={view === "schedule"}
                services={data.services}
                slots={data.slots}
                offersVersion={offersVersion}
                pollingPaused={refreshPending}
                refreshing={listRefreshing}
                refreshError={
                  status === "failed" ? (loadError ?? "refreshFailed") : null
                }
                onRetryRefresh={retryInDrawer}
                onSaved={(slot) => {
                  save("slots", (items) => upsert(items, slot));
                  // A cancellation went through: the subscription is valid.
                  if (slot.status === "OPEN") setPaymentRequired(false);
                }}
                onRefresh={refreshAfterAction}
              />
            )}
            <RoiBanner
              clinicId={clinicId}
              epoch={epoch}
              version={resultsVersion}
              waiting={!data && loading}
            />
          </div>
          {data && (
            <>
              <div hidden={view !== "waitlist"}>
                <WaitlistPanel
                  {...shared}
                  services={data.services}
                  entries={data.waitlist}
                  onSaved={(entry) => {
                    save("waitlist", (items) => upsert(items, entry));
                    // Un retrait fait aussi expirer les offres du patient.
                    if (entry.status === "CANCELLED") reloadOffers();
                  }}
                  onRefresh={refreshAfterAction}
                />
              </div>
              <div hidden={view !== "services"}>
                <ServicesPanel
                  {...shared}
                  services={data.services}
                  onSaved={(service) =>
                    save("services", (items) => upsert(items, service))
                  }
                />
              </div>
            </>
          )}
        </div>

        {/* The QR code does not depend on the lists, but must not be pushed down
            by the waitlist when it arrives. */}
        {(view === "qr" || (view === "waitlist" && (data || !loading))) &&
          (clinicSlug ? (
            <PublicWaitlistLink
              clinicName={clinicName}
              clinicSlug={clinicSlug}
              qr={qr}
            />
          ) : (
            view === "qr" && <p className={card}>{d.qrUnavailable}</p>
          ))}
      </div>
      {clinicSlug && <CounterPoster clinicName={clinicName} qr={qr} />}
    </>
  );
}
