"use client";

import {
  createContext,
  useContext,
  useEffect,
  useState,
  type ReactNode,
} from "react";

interface KnownCount {
  /** Clinic it was read for: another account must not see it. */
  clinicId: number;
  count: number;
}

const CountContext = createContext<KnownCount | null>(null);
const SetCountContext = createContext<(known: KnownCount) => void>(() => {});

/**
 * Lets the dashboard page, which reads the waitlist, give its size to the
 * navigation around it, without a request of its own.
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
