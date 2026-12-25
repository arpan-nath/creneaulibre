"use client";

import {
  useCallback,
  useEffect,
  useRef,
  useState,
  type ReactNode,
} from "react";
import { useLanguage } from "@/i18n/LanguageProvider";
import { isRateLimited } from "@/lib/api";
import { expireSession, type Session } from "@/lib/session";
import { FormAlert } from "../fields";
import { LoadingCard } from "../RequireSession";
import { card, primaryButton, secondaryButton } from "../styles";
import { SubPageHeader, type SubPage } from "./DashboardNav";
import { isAuthError, isForbidden } from "./shared";

type LoadError = "errorForbidden" | "errorRateLimited" | "unknown";

export interface ClinicData<T> {
  data: T | null;
  status: "loading" | "idle" | "failed";
  error: LoadError;
  refresh: () => void;
  /** Applies the result of a successful write to the displayed data. */
  update: (change: (data: T) => T) => void;
}

/**
 * Reads the data of a dashboard sub-page when it is shown, then on demand.
 * `read` must be stable (useCallback): a new one triggers a new read.
 */
export function useClinicData<T>(
  read: (signal: AbortSignal) => Promise<T>,
  epoch: number,
): ClinicData<T> {
  const [data, setData] = useState<T | null>(null);
  const [status, setStatus] = useState<ClinicData<T>["status"]>("loading");
  const [error, setError] = useState<LoadError>("unknown");
  const controllerRef = useRef<AbortController | null>(null);
  /** Successful writes, to discard a read that may predate one of them. */
  const writesRef = useRef(0);

  /** A new read replaces the previous one. */
  const load = useCallback(() => {
    controllerRef.current?.abort();
    const controller = new AbortController();
    controllerRef.current = controller;
    const { signal } = controller;

    async function readLatest(): Promise<T> {
      const writes = writesRef.current;
      const next = await read(signal);
      return writes === writesRef.current ? next : readLatest();
    }

    readLatest().then(
      (next) => {
        if (signal.aborted) return;
        setData(next);
        setStatus("idle");
      },
      (cause: unknown) => {
        if (signal.aborted) return;
        if (isAuthError(cause)) {
          expireSession(epoch);
          return;
        }
        if (isForbidden(cause)) setError("errorForbidden");
        else setError(isRateLimited(cause) ? "errorRateLimited" : "unknown");
        setStatus("failed");
      },
    );
  }, [read, epoch]);

  useEffect(() => {
    load();
    return () => controllerRef.current?.abort();
  }, [load]);

  function refresh() {
    setStatus("loading");
    load();
  }

  function update(change: (data: T) => T) {
    writesRef.current += 1;
    setData((current) => current && change(current));
  }

  return { data, status, error, refresh, update };
}

/** Layout of a dashboard sub-page, with its loading and failure states. */
export function ClinicPage<T>({
  page,
  title,
  session,
  source: { data, status, error, refresh },
  loadingLabel,
  loadFailed,
  children,
}: {
  page: SubPage;
  title: string;
  session: Session;
  source: ClinicData<T>;
  loadingLabel: string;
  /** Message for a first read that failed without a specific cause. */
  loadFailed: string;
  children: (data: T) => ReactNode;
}) {
  const { t } = useLanguage();
  const d = t.dashboard;
  const loading = status === "loading";
  const genericFailure = data ? t.nav.refreshFailed : loadFailed;

  return (
    <div className="mx-auto max-w-5xl px-4 py-8 sm:py-12">
      <SubPageHeader page={page} title={title} session={session}>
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
      </SubPageHeader>

      {!data && loading && <LoadingCard label={loadingLabel} />}

      {status === "failed" && (
        <div className={data ? "mb-6" : card}>
          <FormAlert message={error === "unknown" ? genericFailure : d[error]} />
          <button
            type="button"
            onClick={refresh}
            className={`${data ? secondaryButton : primaryButton} mt-4 w-full sm:w-auto`}
          >
            {d.retry}
          </button>
        </div>
      )}

      {data && children(data)}
    </div>
  );
}
