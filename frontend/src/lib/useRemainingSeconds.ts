import { useCallback, useSyncExternalStore } from "react";
import type { IsoDateString } from "@/types/api";

/**
 * Whole seconds left before an instant, refreshed every second, 0 once it has
 * passed. Null while prerendering and hydrating, without an instant to wait
 * for, or when the date cannot be read.
 */
export function useRemainingSeconds(iso: IsoDateString | null): number | null {
  const deadline = iso === null ? NaN : Date.parse(iso);

  const subscribe = useCallback(
    (onTick: () => void) => {
      if (Number.isNaN(deadline)) return () => {};
      const timer = setInterval(() => {
        if (Date.now() >= deadline) clearInterval(timer);
        onTick();
      }, 1000);
      return () => clearInterval(timer);
    },
    [deadline],
  );

  return useSyncExternalStore(
    subscribe,
    () =>
      Number.isNaN(deadline)
        ? null
        : Math.max(0, Math.ceil((deadline - Date.now()) / 1000)),
    () => null,
  );
}
