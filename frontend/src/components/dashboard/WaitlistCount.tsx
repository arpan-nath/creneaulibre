"use client";

import { usePathname } from "next/navigation";
import {
  createContext,
  useContext,
  useEffect,
  useState,
  type ReactNode,
} from "react";
import { listWaitlist } from "@/lib/api";
import type { WaitlistEntryDto } from "@/types/api";

interface KnownCount {
  /** Clinic it was read for: another account must not see it. */
  clinicId: number;
  count: number;
}

const CountContext = createContext<KnownCount | null>(null);
const SetCountContext = createContext<(known: KnownCount) => void>(() => {});

/** Entries still in the queue: neither claimed nor cancelled. */
export function countActive(entries: WaitlistEntryDto[]): number {
  return entries.filter(
    ({ status }) => status === "WAITING" || status === "NOTIFIED",
  ).length;
}

/**
 * Shares the size of the waitlist with the navigation. The dashboard page,
 * which reads the list anyway, provides it with useShareWaitlistCount; on the
 * other pages, WaitlistCountLoader reads it if it is still unknown.
 */
export function WaitlistCountProvider({ children }: { children: ReactNode }) {
  const [known, setKnown] = useState<KnownCount | null>(null);
  return (
    <SetCountContext value={setKnown}>
      <CountContext value={known}>{children}</CountContext>
    </SetCountContext>
  );
}

/** People still waiting in this clinic, or null until the list was read. */
export function useWaitlistCount(clinicId: number): number | null {
  const known = useContext(CountContext);
  return known?.clinicId === clinicId ? known.count : null;
}

/** The last count stays known after leaving the page. */
export function useShareWaitlistCount(clinicId: number, count: number | null) {
  const setCount = useContext(SetCountContext);
  useEffect(() => {
    if (count !== null) setCount({ clinicId, count });
  }, [setCount, clinicId, count]);
}

/**
 * Reads the count when a sub-page is opened directly. /dashboard is left alone
 * since it reads the list itself: going there aborts a read in progress, and
 * the count it shares is never read again here.
 * Needs a Suspense boundary, like usePathname.
 */
export function WaitlistCountLoader({ clinicId }: { clinicId: number }) {
  const setCount = useContext(SetCountContext);
  const unknown = useWaitlistCount(clinicId) === null;
  // A boolean, so that moving between sub-pages does not restart the read.
  const onSubPage = usePathname().startsWith("/dashboard/");
  const needed = unknown && onSubPage;

  useEffect(() => {
    if (!needed) return;
    const controller = new AbortController();
    const { signal } = controller;
    listWaitlist(clinicId, signal).then(
      (entries) => {
        if (!signal.aborted) setCount({ clinicId, count: countActive(entries) });
      },
      () => {
        // Only a badge is missing. An expired session is handled by the page.
      },
    );
    return () => controller.abort();
  }, [needed, clinicId, setCount]);

  return null;
}
