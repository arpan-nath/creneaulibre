import { useSyncExternalStore } from "react";
import type { IsoDateString } from "@/types/api";

const DAY_MS = 24 * 60 * 60 * 1000;
const TICK_MS = 60_000;

const listeners = new Set<() => void>();
let now = 0;
let timer: ReturnType<typeof setInterval> | undefined;

function tick() {
  now = Date.now();
  listeners.forEach((listener) => listener());
}

function subscribe(listener: () => void) {
  if (listeners.size === 0) {
    // React reads the snapshot again right after subscribing.
    now = Date.now();
    timer = setInterval(tick, TICK_MS);
  }
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
    if (listeners.size === 0) clearInterval(timer);
  };
}

/** Current time, refreshed every minute. 0 while prerendering. */
export function useNow(): number {
  return useSyncExternalStore(
    subscribe,
    () => (now ||= Date.now()),
    () => 0,
  );
}

/** Days left in the trial, rounded up. 0 if it is over or has no end date. */
export function useTrialDaysLeft(trialEndsAt: IsoDateString | null): number {
  const current = useNow();
  const end = trialEndsAt ? Date.parse(trialEndsAt) : NaN;
  if (Number.isNaN(end)) return 0;
  return Math.max(0, Math.ceil((end - current) / DAY_MS));
}
