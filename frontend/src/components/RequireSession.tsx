"use client";

import { useRouter } from "next/navigation";
import { useEffect, type ReactNode } from "react";
import { useLanguage } from "@/i18n/LanguageProvider";
import { loginUrl } from "@/lib/nextPath";
import {
  refreshSession,
  useSession,
  type AuthenticatedState,
} from "@/lib/session";
import { FormAlert } from "./fields";
import { card, pageShell, primaryButton } from "./styles";

interface RequireSessionProps {
  loadingLabel: string;
  /** Page to come back to after signing in, instead of the dashboard. */
  returnTo?: string;
  children: (auth: AuthenticatedState) => ReactNode;
}

/** Renders a protected page, or sends the visitor to /login. */
export function RequireSession({
  loadingLabel,
  returnTo,
  children,
}: RequireSessionProps) {
  const router = useRouter();
  const { t } = useLanguage();
  const state = useSession();
  const { status } = state;

  // Covers arriving signed out, signing out, and an expired session.
  useEffect(() => {
    if (status === "anonymous") router.replace(loginUrl(returnTo));
  }, [status, returnTo, router]);

  if (state.status === "authenticated") return children(state);

  return (
    <div className={pageShell}>
      {state.status === "error" ? (
        <div className={card}>
          <FormAlert
            message={state.busy ? t.auth.errorBusy : t.auth.sessionUnavailable}
          />
          <button
            type="button"
            onClick={() => void refreshSession()}
            className={`${primaryButton} mt-5 w-full sm:w-auto`}
          >
            {t.auth.retry}
          </button>
        </div>
      ) : (
        <LoadingCard label={loadingLabel} />
      )}
    </div>
  );
}

export function LoadingCard({ label }: { label: string }) {
  return (
    <div className={card}>
      <p role="status" className="font-medium text-stone-700">
        {label}
      </p>
      <div
        aria-hidden="true"
        className="mt-6 space-y-4 motion-safe:animate-pulse"
      >
        <div className="h-7 w-1/2 rounded-lg bg-stone-200" />
        <div className="h-16 w-full rounded-xl bg-stone-200" />
        <div className="h-16 w-full rounded-xl bg-stone-200" />
      </div>
    </div>
  );
}
