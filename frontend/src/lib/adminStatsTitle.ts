import { useSyncExternalStore } from "react";

const listeners = new Set<() => void>();
/** Number of stats views on the page: two can overlap during a transition. */
let shown = 0;

function change(delta: number) {
  shown += delta;
  listeners.forEach((listener) => listener());
}

/**
 * Effect of the stats view, once the API has confirmed that the user is an
 * admin. Before that, the tab keeps the default title, so that the page does
 * not tell what it is to anyone else.
 */
export function showAdminStatsTitle(): () => void {
  change(1);
  return () => change(-1);
}

function subscribe(listener: () => void) {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
}

export function useAdminStatsShown(): boolean {
  return useSyncExternalStore(
    subscribe,
    () => shown > 0,
    () => false,
  );
}
