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

export const DELIVERY_POLL_MS = 5_000;
/** Counted from the first successful read, hidden time included. */
export const DELIVERY_POLL_LIMIT_MS = 120_000;

/** An email that was sent is final: nothing confirms its delivery. */
function isInProgress({ channel, status }: DeliveryItem): boolean {
  return status === "PENDING" || (status === "SENT" && channel === "SMS");
}

interface Read {
  /** first: asked by the user or the dashboard. retry: after a SERVICE_BUSY. */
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
}

export interface SlotDeliveriesOptions extends Pick<PanelProps, "onError"> {
  /** Must not change while mounted: use it as a key. */
  slotId: number;
  /** Changes when the deliveries have to be read again. */
  version: string;
  /** A delayed read of the dashboard is coming: no automatic read until then. */
  paused: boolean;
}

/**
 * Deliveries of a slot, read at once, then every 5 seconds while one is in
 * progress. There is a single read at a time, and none while the page is hidden.
 */
export function useSlotDeliveries({
  slotId,
  version,
  paused,
  onError,
}: SlotDeliveriesOptions) {
  const [attempt, setAttempt] = useState(0);
  const [result, setResult] = useState<Result | null>(null);
  /** End of the polling, known after the first successful read. */
  const pollUntilRef = useRef<number | null>(null);
  /** According to the last successful read. */
  const inProgressRef = useRef(false);
  const request = `${version}-${attempt}`;

  const isPaused = useEffectEvent(() => paused);
  const toMessage = useEffectEvent((error: unknown): MessageKey => {
    // For the others, onError would read the dashboard, hence this, in a loop.
    if (isAccessDenied(error)) return onError(error);
    if (isServiceBusy(error)) return "errorBusy";
    return error instanceof ApiError && error.status === 404
      ? "deliveriesUnavailable"
      : "deliveriesFailed";
  });

  useEffect(() => {
    let next: Read | null = null;
    let current: { read: Read; controller: AbortController } | null = null;
    let timer: ReturnType<typeof setTimeout> | undefined;

    function plan(read: Read | null) {
      next = read;
      clearTimeout(timer);
      if (!read || document.visibilityState !== "visible") return;
      timer = setTimeout(() => start(read), Math.max(0, read.at - Date.now()));
    }

    function planPoll() {
      plan(
        inProgressRef.current
          ? { kind: "poll", at: Date.now() + DELIVERY_POLL_MS }
          : null,
      );
    }

    function start(read: Read) {
      if (read.kind !== "first" && isPaused()) {
        plan({ ...read, at: Date.now() + DELIVERY_POLL_MS });
        return;
      }
      next = null;
      if (
        read.kind === "poll" &&
        pollUntilRef.current !== null &&
        Date.now() >= pollUntilRef.current
      ) {
        return;
      }
      const controller = new AbortController();
      const { signal } = controller;
      current = { read, controller };
      getSlotDeliveries(slotId, signal).then(
        ({ items }) => {
          if (signal.aborted) return;
          current = null;
          pollUntilRef.current ??= Date.now() + DELIVERY_POLL_LIMIT_MS;
          inProgressRef.current = items.some(isInProgress);
          setResult({ request, items, error: null, retrying: false });
          planPoll();
        },
        (error: unknown) => {
          if (signal.aborted) return;
          current = null;
          const message = toMessage(error);
          const retrying = isServiceBusy(error) && read.kind !== "retry";
          // A failed read does not erase the deliveries on screen.
          setResult((known) => ({
            request,
            items: known?.items ?? null,
            error: message,
            retrying,
          }));
          if (retrying) {
            plan({ kind: "retry", at: Date.now() + busyDelayMs(error) });
          } else if (
            message === "deliveriesFailed" &&
            read.kind !== "retry" &&
            !isRateLimited(error)
          ) {
            planPoll();
          }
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

  const loading = result?.request !== request;
  return {
    items: result?.items ?? null,
    loading,
    error: loading ? null : result.error,
    retrying: !loading && result.retrying,
    retry: () => setAttempt((value) => value + 1),
  };
}
