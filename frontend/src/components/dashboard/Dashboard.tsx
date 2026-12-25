"use client";

import { useRouter } from "next/navigation";
import {
  useCallback,
  useEffect,
  useRef,
  useState,
  type KeyboardEvent,
} from "react";
import { useLanguage } from "@/i18n/LanguageProvider";
import { getServices, listSlots, listWaitlist } from "@/lib/api";
import {
  clearSession,
  getSession,
  useSession,
  type Session,
} from "@/lib/session";
import type { ServiceDto, SlotDto, WaitlistEntryDto } from "@/types/api";
import { FormAlert } from "../fields";
import { card, primaryButton, secondaryButton } from "../styles";
import { ServicesPanel } from "./ServicesPanel";
import {
  isAuthError,
  isForbidden,
  isUncertain,
  toMessageKey,
  type MessageKey,
} from "./shared";
import { SlotsPanel } from "./SlotsPanel";
import { WaitlistPanel } from "./WaitlistPanel";

export function Dashboard() {
  const router = useRouter();
  const session = useSession();

  // Couvre l'arrivée sans session, la déconnexion et l'expiration du jeton.
  useEffect(() => {
    if (session === null) router.replace("/login");
  }, [session, router]);

  if (!session) return <DashboardLoading />;
  // La clé écarte les données de la clinique précédente au changement de compte.
  return <ClinicDashboard key={session.token} session={session} />;
}

type Tab = "slots" | "waitlist" | "services";

const TABS: readonly { id: Tab; label: MessageKey }[] = [
  { id: "slots", label: "slotsTab" },
  { id: "waitlist", label: "waitlistTab" },
  { id: "services", label: "servicesTab" },
];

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

function ClinicDashboard({ session }: { session: Session }) {
  const { token, clinicId, email } = session;
  const { t } = useLanguage();
  const d = t.dashboard;
  const [data, setData] = useState<ClinicData | null>(null);
  const [status, setStatus] = useState<"loading" | "idle" | "failed">(
    "loading",
  );
  /** Le dernier échec de lecture était un 403. */
  const [forbidden, setForbidden] = useState(false);
  /** Change quand les offres affichées doivent être relues. */
  const [offersVersion, setOffersVersion] = useState(0);
  const [tab, setTab] = useState<Tab>("slots");
  const controllerRef = useRef<AbortController | null>(null);
  /** Nombre d'écritures réussies, pour écarter une lecture devenue ancienne. */
  const writesRef = useRef(0);

  const expireSession = useCallback(() => {
    // Un refus tardif ne doit pas effacer une session ouverte entre-temps.
    if (getSession()?.token === token) clearSession();
  }, [token]);

  /** Lit les trois listes. Une nouvelle lecture annule la précédente. */
  const load = useCallback(() => {
    controllerRef.current?.abort();
    const controller = new AbortController();
    controllerRef.current = controller;
    const { signal } = controller;

    async function fetchAll(): Promise<ClinicData> {
      const writes = writesRef.current;
      const [services, slots, waitlist] = await Promise.all([
        getServices(token, clinicId, signal),
        listSlots(token, clinicId, undefined, signal),
        listWaitlist(token, clinicId, signal),
      ]);
      // Une écriture a abouti pendant la lecture : celle-ci peut l'ignorer.
      if (writes !== writesRef.current) return fetchAll();
      return { services, slots, waitlist };
    }

    fetchAll().then(
      (next) => {
        if (signal.aborted) return;
        setData(next);
        setStatus("idle");
      },
      (error: unknown) => {
        if (signal.aborted) return;
        if (isAuthError(error)) expireSession();
        else {
          setForbidden(isForbidden(error));
          setStatus("failed");
        }
      },
    );
  }, [token, clinicId, expireSession]);

  useEffect(() => {
    load();
    return () => controllerRef.current?.abort();
  }, [load]);

  function reloadOffers() {
    setOffersVersion((current) => current + 1);
  }

  function refresh() {
    setStatus("loading");
    reloadOffers();
    load();
  }

  function handleError(error: unknown): MessageKey {
    if (isAuthError(error)) expireSession();
    else if (isUncertain(error)) refresh();
    return toMessageKey(error);
  }

  function save<K extends keyof ClinicData>(
    key: K,
    update: (items: ClinicData[K]) => ClinicData[K],
  ) {
    writesRef.current += 1;
    setData((current) => current && { ...current, [key]: update(current[key]) });
  }

  function handleTabKeys(event: KeyboardEvent<HTMLDivElement>) {
    const index = TABS.findIndex(({ id }) => id === tab);
    let next: number;
    if (event.key === "ArrowRight") next = (index + 1) % TABS.length;
    else if (event.key === "ArrowLeft") {
      next = (index - 1 + TABS.length) % TABS.length;
    } else if (event.key === "Home") next = 0;
    else if (event.key === "End") next = TABS.length - 1;
    else return;
    event.preventDefault();
    setTab(TABS[next].id);
    document.getElementById(`dashboard-tab-${TABS[next].id}`)?.focus();
  }

  const loading = status === "loading";
  const shared = { session, onError: handleError };

  return (
    <div className="mx-auto max-w-5xl px-4 py-8 sm:py-12">
      <div className="mb-6 flex flex-wrap items-end justify-between gap-4">
        <div className="min-w-0">
          <h1 className="text-3xl font-bold tracking-tight">{d.title}</h1>
          <p className="mt-1 text-stone-700">
            {d.signedInAs} <strong className="break-all">{email}</strong>
          </p>
        </div>
        <div className="flex flex-wrap gap-2">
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
          <button
            type="button"
            onClick={clearSession}
            className={secondaryButton}
          >
            {d.logout}
          </button>
        </div>
      </div>

      {!data && loading && <LoadingCard />}

      {!data && status === "failed" && (
        <div className={card}>
          <FormAlert message={forbidden ? d.errorForbidden : d.loadFailed} />
          <button
            type="button"
            onClick={refresh}
            className={`${primaryButton} mt-5 w-full sm:w-auto`}
          >
            {d.retry}
          </button>
        </div>
      )}

      {data && (
        <>
          {status === "failed" && (
            <div className="mb-6">
              <FormAlert
                message={forbidden ? d.errorForbidden : d.refreshFailed}
              />
              <button
                type="button"
                onClick={refresh}
                className={`${secondaryButton} mt-3`}
              >
                {d.retry}
              </button>
            </div>
          )}
          <div
            role="tablist"
            aria-label={d.sections}
            onKeyDown={handleTabKeys}
            className="mb-6 grid grid-cols-3 rounded-lg bg-stone-200 p-1"
          >
            {TABS.map(({ id, label }) => (
              <button
                key={id}
                id={`dashboard-tab-${id}`}
                type="button"
                role="tab"
                aria-selected={tab === id}
                aria-controls={`dashboard-panel-${id}`}
                tabIndex={tab === id ? 0 : -1}
                onClick={() => setTab(id)}
                className="min-h-11 rounded-md px-1 text-sm font-semibold text-stone-700 hover:text-stone-900 aria-selected:bg-white aria-selected:text-teal-800 aria-selected:shadow-sm sm:text-base"
              >
                {d[label]}
              </button>
            ))}
          </div>
          {/* Les panneaux masqués restent montés pour garder les saisies. */}
          {TABS.map(({ id }) => (
            <div
              key={id}
              id={`dashboard-panel-${id}`}
              role="tabpanel"
              aria-labelledby={`dashboard-tab-${id}`}
              hidden={tab !== id}
            >
              {id === "slots" && (
                <SlotsPanel
                  {...shared}
                  services={data.services}
                  slots={data.slots}
                  offersVersion={offersVersion}
                  onSaved={(slot) =>
                    save("slots", (items) => upsert(items, slot))
                  }
                  onRefresh={refresh}
                />
              )}
              {id === "waitlist" && (
                <WaitlistPanel
                  {...shared}
                  services={data.services}
                  entries={data.waitlist}
                  onSaved={(entry) => {
                    save("waitlist", (items) => upsert(items, entry));
                    // Un retrait fait aussi expirer les offres du patient.
                    if (entry.status === "CANCELLED") reloadOffers();
                  }}
                  onRefresh={refresh}
                />
              )}
              {id === "services" && (
                <ServicesPanel
                  {...shared}
                  services={data.services}
                  onSaved={(service) =>
                    save("services", (items) => upsert(items, service))
                  }
                />
              )}
            </div>
          ))}
        </>
      )}
    </div>
  );
}

function LoadingCard() {
  const { t } = useLanguage();
  return (
    <div className={card}>
      <p role="status" className="font-medium text-stone-700">
        {t.dashboard.loading}
      </p>
      <div
        aria-hidden="true"
        className="mt-6 space-y-4 motion-safe:animate-pulse"
      >
        <div className="h-7 w-1/2 rounded bg-stone-200" />
        <div className="h-16 w-full rounded-lg bg-stone-200" />
        <div className="h-16 w-full rounded-lg bg-stone-200" />
      </div>
    </div>
  );
}

function DashboardLoading() {
  return (
    <div className="mx-auto max-w-5xl px-4 py-8 sm:py-12">
      <LoadingCard />
    </div>
  );
}
