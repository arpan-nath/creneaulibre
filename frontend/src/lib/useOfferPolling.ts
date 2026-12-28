import { useEffect, useEffectEvent } from "react";

export const OFFER_POLL_MS = 12_000;

/**
 * Calls `poll` every 12 seconds while `active` and while the page is visible,
 * and at once when it becomes visible again. Its signal is aborted when the
 * page is hidden, when `active` ends, and on unmount.
 */
export function useOfferPolling(
  active: boolean,
  /** Must handle its own failures. */
  poll: (signal: AbortSignal) => Promise<void>,
) {
  const onPoll = useEffectEvent(poll);

  useEffect(() => {
    if (!active) return;
    let timer: ReturnType<typeof setInterval> | undefined;
    let inFlight: AbortController | null = null;

    async function run() {
      // A slow answer is awaited rather than replaced: aborting it at every
      // tick would never let one through. Requests have their own timeout.
      if (inFlight) return;
      const controller = new AbortController();
      inFlight = controller;
      try {
        await onPoll(controller.signal);
      } finally {
        if (inFlight === controller) inFlight = null;
      }
    }

    function stop() {
      clearInterval(timer);
      timer = undefined;
      inFlight?.abort();
      inFlight = null;
    }

    function start() {
      stop();
      timer = setInterval(() => void run(), OFFER_POLL_MS);
    }

    function handleVisibility() {
      if (document.visibilityState === "visible") {
        start();
        void run();
      } else stop();
    }

    if (document.visibilityState === "visible") start();
    document.addEventListener("visibilitychange", handleVisibility);
    return () => {
      document.removeEventListener("visibilitychange", handleVisibility);
      stop();
    };
  }, [active]);
}
