import { useSyncExternalStore } from "react";

const listeners = new Set<() => void>();
/** Number of 404 contents on the page: two can overlap during a transition. */
let shown = 0;

function change(delta: number) {
  shown += delta;
  listeners.forEach((listener) => listener());
}

/** Effect of the 404 content, so that the tab title matches it at any URL. */
export function showNotFound(): () => void {
  change(1);
  return () => change(-1);
}

function subscribe(listener: () => void) {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
}

export function useNotFoundShown(): boolean {
  return useSyncExternalStore(
    subscribe,
    () => shown > 0,
    () => false,
  );
}
