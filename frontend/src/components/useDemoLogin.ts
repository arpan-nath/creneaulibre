"use client";

import { useLayoutEffect, useRef, useState } from "react";
import type { Dictionary } from "@/i18n/dictionaries";
import { ApiError, isRateLimited, loginDemo } from "@/lib/api";
import { signIn } from "@/lib/session";

/** A key rather than a text, so that the message follows a language change. */
type MessageKey = keyof Dictionary["demo"];

function toMessageKey(error: unknown): MessageKey {
  if (isRateLimited(error)) return "errorRateLimited";
  if (error instanceof ApiError && error.status === 0) return "errorNetwork";
  return "errorGeneric";
}

/**
 * Creates a demo clinic and opens its session. `pending` stays true after a
 * success, until the page is left: `onReady` is expected to navigate.
 */
export function useDemoLogin(onReady?: () => void) {
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<MessageKey | null>(null);
  /** Synchronous lock: two clicks can precede the next render. */
  const lockRef = useRef(false);
  /** False once the visitor has left, even if Next keeps the page mounted. */
  const shownRef = useRef(false);

  useLayoutEffect(() => {
    shownRef.current = true;
    return () => {
      shownRef.current = false;
      setError(null);
      // A request still running keeps the lock, and releases it by itself.
      if (!lockRef.current) setPending(false);
    };
  }, []);

  async function start() {
    if (lockRef.current) return;
    lockRef.current = true;
    setPending(true);
    setError(null);
    let failure: MessageKey | null = null;
    try {
      await loginDemo();
      try {
        // Reads /auth/me, which also returns the subscription of the clinic.
        await signIn();
      } catch (cause) {
        failure = isRateLimited(cause) ? "errorRateLimited" : "errorSession";
      }
    } catch (cause) {
      failure = toMessageKey(cause);
    }
    lockRef.current = false;
    if (failure || !shownRef.current) {
      setPending(false);
      if (shownRef.current) setError(failure);
      return;
    }
    onReady?.();
  }

  return { pending, error, start };
}
