import { useEffect, useEffectEvent, useRef, useState } from "react";
import {
  ApiError,
  busyDelayMs,
  getSlotDeliveries,
  isRateLimited,
  isServiceBusy,
} from "@/lib/api";
import type { DeliveryItem } from "@/types/api";
import { isAccessDenied, type MessageKey, type PanelProps } from "./shared";

/** At first, when most of the messages are delivered. */
export const DELIVERY_POLL_MS = 5_000;
export const DELIVERY_FAST_PHASE_MS = 120_000;
/** From 2 to 10 minutes. */
export const DELIVERY_SLOW_POLL_MS = 30_000;
export const DELIVERY_MEDIUM_PHASE_MS = 600_000;
/** Last phase, until the end of the window. */
export const DELIVERY_LATER_POLL_MS = 60_000;
/**
 * Counted from the first successful read of the window, hidden time included.
 * A send takes at most about 11 minutes without Retry-After, about 22 minutes
 * with it, and never goes past the offer deadline, 30 minutes by default.
 */
export const DELIVERY_POLL_LIMIT_MS = 1_800_000;
/** Windows opened by a new wave, or by the user, in one open panel. */
export const DELIVERY_MAX_WINDOWS = 10;

/**
 * An email that was sent is final: nothing confirms its delivery. So is a status
 * that this frontend does not know.
 */
function isInProgress({ channel, status }: DeliveryItem): boolean {
  return status === "PENDING" || (status === "SENT" && channel === "SMS");
}

function isObject(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

/** Checks what the display cannot do without. The rest may be unknown. */
function isDeliveryItem(value: unknown): value is DeliveryItem {
  return (
    isObject(value) &&
    isObject(value.recipient) &&
    typeof value.recipient.displayName === "string" &&
    typeof value.recipient.maskedContact === "string"
  );
}

/** Null if the response is invalid. Never log it: it holds patient data. */
function readItems(response: unknown): DeliveryItem[] | null {
  if (!isObject(response) || !Array.isArray(response.items)) return null;
  const items: unknown[] = response.items;
  return items.every(isDeliveryItem) ? items : null;
}

interface Read {
  /** first: asked by the user or the dashboard. retry: after a busy answer. */
  kind: "first" | "retry" | "poll";
  /** When it is due. */
  at: number;
}

interface Result {
  /** Request that this result answers. */
  request: string;
  /** Null until a read succeeds. */
  items: DeliveryItem[] | null;
  error: MessageKey | null;
  /** The automatic retry has not answered yet. */
  retrying: boolean;
  /** The window ended while something was still in progress. */
  expired: boolean;
}

export interface SlotDeliveriesOptions extends Pick<PanelProps, "onError"> {
  /** Must not change while mounted: use it as a key. */
  slotId: number;
  /** Another value starts the tracking again. */
  version: string;
  /** A delayed read of the dashboard is coming: no automatic read until then. */
  paused: boolean;
}

/**
 * Deliveries of a slot, read at once, then regularly for 30 minutes while one is
 * in progress. There is a single read at a time, and none while the page is
 * hidden. A new version, a failure or « Réessayer » never starts another
 * window. A read that brings an id not seen before in this panel, a new wave,
 * starts another window of 30 minutes, at most DELIVERY_MAX_WINDOWS windows in
 * all. After the pause, « Actualiser » starts another one too.
 */
export function useSlotDeliveries({
  slotId,
  version,
  paused,
  onError,
}: SlotDeliveriesOptions) {
  const [attempt, setAttempt] = useState(0);
  const [result, setResult] = useState<Result | null>(null);
  /** According to the last successful read. */
  const inProgressRef = useRef(false);
  /** No automatic read before this time, whatever the version. */
  const busyUntilRef = useRef(0);
  /**
   * Start of the window: its first successful read, or its first read if none
   * succeeded yet. Kept across version changes and failed reads. Only a new
   * wave, or « Actualiser » after the pause, starts another window.
   */
  const windowStartRef = useRef<number | null>(null);
  /** The window ended while something was still in progress. */
  const expiredRef = useRef(false);
  /** A read of the window succeeded: its start is then that read. */
  const succeededRef = useRef(false);
  /** Ids received in this panel, to know a new wave. */
  const seenIdsRef = useRef(new Set<unknown>());
  /** Windows opened in this panel, the first one included. */
  const windowsRef = useRef(1);
  const request = `${version}-${attempt}`;

  const isPaused = useEffectEvent(() => paused);
  const toMessage = useEffectEvent((error: unknown): MessageKey => {
    // For the others, onError would read the dashboard, hence this, in a loop.
    if (isAccessDenied(error)) return onError(error);
    if (isRateLimited(error)) return "errorRateLimited";
    if (isServiceBusy(error)) return "errorBusy";
    if (error instanceof ApiError) {
      if (error.status === 404) return "deliveriesUnavailable";
      // A success whose body is not JSON.
      if (error.status >= 200 && error.status < 300) return "deliveriesInvalid";
    }
    return "deliveriesFailed";
  });

  useEffect(() => {
    let next: Read | null = null;
    let current: { read: Read; controller: AbortController } | null = null;
    let timer: ReturnType<typeof setTimeout> | undefined;

    function plan(read: Read | null) {
      next = read;
      clearTimeout(timer);
      if (!read || document.visibilityState !== "visible") return;
      let at = Math.max(read.at, busyUntilRef.current);
      const windowStart = windowStartRef.current;
      // Never scheduled after the end of the window, even during a Retry-After
      // wait: the pause is then said on time, without a read.
      if (read.kind !== "first" && windowStart !== null) {
        at = Math.min(at, windowStart + DELIVERY_POLL_LIMIT_MS);
      }
      timer = setTimeout(() => start(read), Math.max(0, at - Date.now()));
    }

    function planPoll() {
      if (!inProgressRef.current) {
        plan(null);
        return;
      }
      const now = Date.now();
      const start0 = windowStartRef.current;
      const elapsed = start0 === null ? 0 : now - start0;
      const delay =
        elapsed < DELIVERY_FAST_PHASE_MS
          ? DELIVERY_POLL_MS
          : elapsed < DELIVERY_MEDIUM_PHASE_MS
            ? DELIVERY_SLOW_POLL_MS
            : DELIVERY_LATER_POLL_MS;
      // Not later than the end of the window, to say so on time.
      // A failed read never leaves the window without an end.
      const end =
        start0 === null
          ? now + DELIVERY_POLL_LIMIT_MS
          : start0 + DELIVERY_POLL_LIMIT_MS;
      plan({ kind: "poll", at: Math.min(now + delay, end) });
    }

    function fail(read: Read, error: MessageKey, retrying = false) {
      const unavailable = error === "deliveriesUnavailable";
      if (unavailable) inProgressRef.current = false;
      // Any other failed read does not erase the deliveries on screen.
      setResult((known) => ({
        request,
        items: unavailable ? null : (known?.items ?? null),
        error,
        retrying,
        // A failed read does not end the pause.
        expired: expiredRef.current,
      }));
      if (retrying) {
        plan({ kind: "retry", at: busyUntilRef.current });
      } else if (
        (error === "deliveriesFailed" || error === "deliveriesInvalid") &&
        read.kind !== "retry"
      ) {
        planPoll();
      }
    }

    function start(read: Read) {
      const windowStart = windowStartRef.current;
      if (
        read.kind !== "first" &&
        windowStart !== null &&
        Date.now() >= windowStart + DELIVERY_POLL_LIMIT_MS
      ) {
        next = null;
        expiredRef.current = true;
        // Nothing is retried any more: the button is left.
        setResult(
          (known) => known && { ...known, expired: true, retrying: false },
        );
        return;
      }
      if (read.kind !== "first" && isPaused()) {
        plan({ ...read, at: Date.now() + DELIVERY_POLL_MS });
        return;
      }
      next = null;
      // Until a read succeeds, the window starts at its first read.
      windowStartRef.current ??= Date.now();
      const controller = new AbortController();
      const { signal } = controller;
      current = { read, controller };
      getSlotDeliveries(slotId, signal).then(
        (response) => {
          if (signal.aborted) return;
          current = null;
          const items = readItems(response);
          if (!items) {
            fail(read, "deliveriesInvalid");
            return;
          }
          // A new wave: an id not seen before in this panel.
          const ids = items
            .map((item) => (item as { id?: unknown }).id)
            .filter((id) => id !== undefined && id !== null);
          const newWave =
            seenIdsRef.current.size > 0 &&
            ids.some((id) => !seenIdsRef.current.has(id));
          for (const id of ids) seenIdsRef.current.add(id);
          if (newWave && windowsRef.current < DELIVERY_MAX_WINDOWS) {
            windowsRef.current += 1;
            windowStartRef.current = Date.now();
            succeededRef.current = true;
            expiredRef.current = false;
          }
          // The first success starts the window, once.
          if (!succeededRef.current) {
            succeededRef.current = true;
            windowStartRef.current = Date.now();
          }
          inProgressRef.current = items.some(isInProgress);
          setResult({
            request,
            items,
            error: null,
            retrying: false,
            expired: expiredRef.current,
          });
          if (expiredRef.current) plan(null);
          else planPoll();
        },
        (error: unknown) => {
          if (signal.aborted) return;
          current = null;
          const busy = isServiceBusy(error) || isRateLimited(error);
          if (busy) busyUntilRef.current = Date.now() + busyDelayMs(error);
          fail(read, toMessage(error), busy && read.kind !== "retry");
        },
      );
    }

    function handleVisibility() {
      if (document.visibilityState === "visible") {
        // A busy API is still left alone for the time that it asked.
        plan(next?.kind === "poll" ? { ...next, at: Date.now() } : next);
        return;
      }
      clearTimeout(timer);
      if (!current) return;
      // Done again, for the same reason, once the page is visible.
      current.controller.abort();
      next = { ...current.read, at: Date.now() };
      current = null;
    }

    plan({ kind: "first", at: Date.now() });
    document.addEventListener("visibilitychange", handleVisibility);
    return () => {
      document.removeEventListener("visibilitychange", handleVisibility);
      clearTimeout(timer);
      current?.controller.abort();
    };
  }, [slotId, request]);

  /**
   * Asked by the user: reads at once, even during a Retry-After wait. After the
   * pause, « Actualiser » starts a new window; « Réessayer », after a failure,
   * never does, nor does anything before the pause.
   */
  function restart(byUser = false) {
    busyUntilRef.current = 0;
    if (byUser && expiredRef.current) {
      expiredRef.current = false;
      windowStartRef.current = null;
      succeededRef.current = false;
      windowsRef.current += 1;
    }
    setResult((known) => known && { ...known, error: null });
    setAttempt((value) => value + 1);
  }

  const loading = result?.request !== request;
  // A new version waits for as long as the API asked: the reason stays shown.
  const waiting =
    loading &&
    (result?.error === "errorBusy" || result?.error === "errorRateLimited");
  const shown = loading && !waiting ? null : result;
  return {
    items: result?.items ?? null,
    loading,
    error: shown?.error ?? null,
    retrying: waiting || (shown?.retrying ?? false),
    expired: shown?.expired ?? false,
    restart,
  };
}
