"use client";

import { useEffect, useRef, useState, type ReactNode } from "react";
import type { Dictionary } from "@/i18n/dictionaries";
import { useLanguage } from "@/i18n/LanguageProvider";
import {
  ApiError,
  getUnsubscribe,
  isRateLimited,
  isServiceBusy,
  unsubscribeEmail,
} from "@/lib/api";
import { fill, useAction, withClinicName } from "./dashboard/shared";
import { FormAlert } from "./fields";
import { usePublishClinicName } from "./PatientClinicProvider";
import { StatusPanel } from "./StatusPanel";
import { card, narrowShell, primaryButton, skeleton } from "./styles";

/** Keys rather than texts, to follow a change of language. */
type MessageKey = keyof Dictionary["unsubscribe"];

type UnsubscribeState =
  | { kind: "loading" }
  /** error: why the last attempt to unsubscribe did not go through. */
  | { kind: "ready"; clinicName: string; error?: MessageKey }
  | { kind: "done"; clinicName: string }
  | { kind: "recorded"; clinicName?: string }
  | { kind: "notFound" }
  | { kind: "loadError"; error: MessageKey };

function fromError(error: unknown, fallback: UnsubscribeState) {
  return error instanceof ApiError && error.status === 404
    ? ({ kind: "notFound" } as const)
    : fallback;
}

function toMessageKey(error: unknown, fallback: MessageKey): MessageKey {
  if (isRateLimited(error)) return "errorRateLimited";
  if (isServiceBusy(error)) return "errorBusy";
  return fallback;
}

export function Unsubscribe({ token }: { token: string }) {
  const { t } = useLanguage();
  const u = t.unsubscribe;
  const [state, setState] = useState<UnsubscribeState>({ kind: "loading" });
  const [attempt, setAttempt] = useState(0);
  const { pending, run } = useAction();
  const titleRef = useRef<HTMLHeadingElement>(null);
  const ready = state.kind === "ready";
  const recorded = state.kind === "recorded";
  const recordedRef = useRef<HTMLHeadingElement>(null);

  useEffect(() => {
    if (recorded) recordedRef.current?.focus();
  }, [recorded]);

  // Only reads: mail scanners open the links of an email by themselves.
  useEffect(() => {
    const controller = new AbortController();
    // Next can hide then show the page again, which reruns the effects: only
    // the loading screen is replaced, never an outcome.
    const settle = (next: UnsubscribeState) => {
      if (controller.signal.aborted) return;
      setState((current) => (current.kind === "loading" ? next : current));
    };
    getUnsubscribe(token, controller.signal).then(
      (answer) =>
        settle(
          "code" in answer
            ? { kind: "recorded" }
            : {
                kind: answer.emailUnsubscribed === true ? "done" : "ready",
                clinicName: answer.clinicName,
              },
        ),
      (error: unknown) =>
        settle(
          fromError(error, {
            kind: "loadError",
            error: toMessageKey(error, "errorLoadText"),
          }),
        ),
    );
    return () => controller.abort();
  }, [token, attempt]);

  // The retry button is gone: the title takes the focus.
  useEffect(() => {
    if (ready && attempt > 0) titleRef.current?.focus();
  }, [ready, attempt]);

  usePublishClinicName("clinicName" in state ? state.clinicName : null);

  function reload() {
    setState({ kind: "loading" });
    setAttempt((current) => current + 1);
  }

  /** Safe to repeat after an unclear outcome: the API call is idempotent. */
  function unsubscribe(clinicName: string) {
    void run(async () => {
      setState({ kind: "ready", clinicName });
      try {
        const answer = await unsubscribeEmail(token);
        if ("code" in answer) {
          setState({ kind: "recorded", clinicName });
        } else if (answer.emailUnsubscribed === true) {
          setState({ kind: "done", clinicName });
        } else {
          setState({ kind: "ready", clinicName, error: "errorSubmitText" });
        }
      } catch (error) {
        setState(
          fromError(error, {
            kind: "ready",
            clinicName,
            error: toMessageKey(error, "errorSubmitText"),
          }),
        );
      }
    });
  }

  const withClinic = (text: string, clinicName: string) =>
    fill(text, { clinic: clinicName?.trim() || u.clinicFallback });

  switch (state.kind) {
    case "loading":
      return <UnsubscribeLoading />;

    case "ready": {
      const { clinicName, error } = state;
      return (
        <UnsubscribeCard>
          <h1
            ref={titleRef}
            tabIndex={-1}
            className="text-2xl font-bold tracking-tight text-balance break-words outline-none"
          >
            {withClinic(u.title, clinicName)}
          </h1>
          <p className="mt-2.5 mb-6 break-words text-stone-700">
            {withClinic(u.text, clinicName)}
          </p>
          <FormAlert message={error && u[error]} />
          <button
            type="button"
            disabled={pending}
            onClick={() => unsubscribe(clinicName)}
            className={`${primaryButton} w-full ${error ? "mt-4" : ""}`}
          >
            {pending ? u.submitting : error ? u.retry : u.submit}
          </button>
          <p role="status" className="sr-only">
            {pending ? u.submitting : ""}
          </p>
        </UnsubscribeCard>
      );
    }

    case "done":
      return (
        <UnsubscribeCard>
          <StatusPanel
            tone="success"
            title={withClinic(u.doneTitle, state.clinicName)}
            text={u.doneText}
          />
        </UnsubscribeCard>
      );

    case "recorded":
      return (
        <UnsubscribeCard>
          <div role="status" aria-live="polite" aria-atomic="true">
            <h1
              ref={recordedRef}
              tabIndex={-1}
              className="text-2xl font-bold tracking-tight text-balance break-words outline-none"
            >
              {withClinicName(u.recordedNamed, u.recorded, state.clinicName)}
            </h1>
          </div>
        </UnsubscribeCard>
      );

    case "notFound":
      return (
        <UnsubscribeCard>
          <StatusPanel
            tone="notFound"
            title={u.notFoundTitle}
            text={u.notFoundText}
          />
        </UnsubscribeCard>
      );

    case "loadError":
      return (
        <UnsubscribeCard>
          <StatusPanel
            tone="error"
            title={u.errorTitle}
            text={u[state.error]}
          >
            <button
              type="button"
              onClick={reload}
              className={`${primaryButton} mt-6 w-full`}
            >
              {u.retry}
            </button>
          </StatusPanel>
        </UnsubscribeCard>
      );
  }
}

function UnsubscribeCard({ children }: { children: ReactNode }) {
  return (
    <div className={narrowShell}>
      <div className={card}>{children}</div>
    </div>
  );
}

export function UnsubscribeLoading() {
  const { t } = useLanguage();
  return (
    <UnsubscribeCard>
      <p role="status" className="font-medium text-stone-700">
        {t.unsubscribe.loading}
      </p>
      <div aria-hidden="true" className="mt-6 space-y-4">
        <div className={`${skeleton} h-9 w-3/4`} />
        <div className={`${skeleton} h-5 w-full`} />
        <div className={`${skeleton} h-12 w-full`} />
      </div>
    </UnsubscribeCard>
  );
}
