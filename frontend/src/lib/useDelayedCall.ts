import {
  useCallback,
  useEffect,
  useEffectEvent,
  useRef,
  useState,
} from "react";

const nothingLeft = () => 0;

/**
 * Calls `call` once, some time after `schedule(ms)`. There is a single timer:
 * scheduling again restarts it, never for less than the time that was left.
 * It only runs while the page is visible: hiding the page cancels it, and
 * showing it again waits for the time that was left.
 */
export function useDelayedCall(call: () => void) {
  const onDue = useEffectEvent(call);
  /** A new object for each request, so that each one restarts the timer. */
  const [delay, setDelay] = useState<{ ms: number } | null>(null);
  /** Time left before the pending call, 0 without one. */
  const timeLeftRef = useRef<() => number>(nothingLeft);

  useEffect(() => {
    if (!delay) return;
    let timer: ReturnType<typeof setTimeout> | undefined;
    let remaining = delay.ms;
    let startedAt = 0;

    const timeLeft = () =>
      timer === undefined
        ? remaining
        : Math.max(0, remaining - (performance.now() - startedAt));
    timeLeftRef.current = timeLeft;

    function start() {
      if (timer !== undefined) return;
      startedAt = performance.now();
      timer = setTimeout(() => {
        timeLeftRef.current = nothingLeft;
        setDelay(null);
        onDue();
      }, remaining);
    }

    function stop() {
      if (timer === undefined) return;
      remaining = timeLeft();
      clearTimeout(timer);
      timer = undefined;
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

  const schedule = useCallback((ms: number) => {
    const longest = Math.max(ms, timeLeftRef.current());
    // Until the effect starts the timer, for another call in the meantime.
    timeLeftRef.current = () => longest;
    setDelay({ ms: longest });
  }, []);
  const cancel = useCallback(() => {
    timeLeftRef.current = nothingLeft;
    setDelay(null);
  }, []);

  return { pending: delay !== null, schedule, cancel };
}
