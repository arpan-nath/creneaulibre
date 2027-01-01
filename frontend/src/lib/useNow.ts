import { useSyncExternalStore } from "react";

const TICK_MS = 10_000;

function subscribe(onChange: () => void) {
  const timer = setInterval(onChange, TICK_MS);
  return () => clearInterval(timer);
}

// Rounded down: the value must stay the same between two ticks.
const getNow = () => Math.floor(Date.now() / TICK_MS) * TICK_MS;

/** Current time to within 10 seconds, for texts such as "2 minutes ago". */
export function useNow(): number {
  return useSyncExternalStore(subscribe, getNow, getNow);
}
