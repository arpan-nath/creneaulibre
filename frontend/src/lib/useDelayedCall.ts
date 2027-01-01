import { useCallback, useEffect, useEffectEvent, useState } from "react";

/**
 * Calls `call` once, some time after `schedule(ms)`. There is a single timer:
 * scheduling again restarts it, never for less than the delay already asked.
 * It only runs while the page is visible: hiding the page cancels it, and
 * showing it again waits for the time that was left.
 */
export function useDelayedCall(call: () => void) {
  const onDue = useEffectEvent(call);
  /** A new object for each request, so that each one restarts the timer. */
  const [delay, setDelay] = useState<{ ms: number } | null>(null);

  useEffect(() => {
    if (!delay) return;
    let timer: ReturnType<typeof setTimeout> | undefined;
    let remaining = delay.ms;
    let startedAt = 0;

    function start() {
      if (timer !== undefined) return;
      startedAt = performance.now();
      timer = setTimeout(() => {
        setDelay(null);
        onDue();
      }, remaining);
    }

    function stop() {
      if (timer === undefined) return;
      clearTimeout(timer);
      timer = undefined;
      remaining = Math.max(0, remaining - (performance.now() - startedAt));
    }

    function handleVisibility() {
      if (document.visibilityState === "visible") start();
      else stop();
    }

    handleVisibility();
    document.addEventListener("visibilitychange", handleVisibility);
    return () => {
      document.removeEventListener("visibilitychange", handleVisibility);
      stop();
    };
  }, [delay]);

  const schedule = useCallback(
    (ms: number) =>
      setDelay((current) => ({ ms: Math.max(ms, current?.ms ?? 0) })),
    [],
  );
  const cancel = useCallback(() => setDelay(null), []);

  return { pending: delay !== null, schedule, cancel };
}
