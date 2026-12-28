import { useSyncExternalStore } from "react";
import { toTorontoDay } from "./datetime";

function subscribe(onChange: () => void) {
  const timer = setInterval(onChange, 60_000);
  document.addEventListener("visibilitychange", onChange);
  return () => {
    clearInterval(timer);
    document.removeEventListener("visibilitychange", onChange);
  };
}

const getToday = () => toTorontoDay(Date.now());

/** Current day in Toronto ("2026-12-29"), which changes at midnight there. */
export function useToday(): string {
  return useSyncExternalStore(subscribe, getToday, getToday);
}
