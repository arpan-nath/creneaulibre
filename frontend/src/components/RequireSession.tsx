"use client";

import { useRouter } from "next/navigation";
import { useEffect, type ReactNode } from "react";
import { useLanguage } from "@/i18n/LanguageProvider";
import {
  refreshSession,
  useSession,
  type AuthenticatedState,
} from "@/lib/session";
import { FormAlert } from "./fields";
import { card, primaryButton } from "./styles";

interface RequireSessionProps {
  loadingLabel: string;
  children: (auth: AuthenticatedState) => ReactNode;
}

/** Renders a protected page, or sends the visitor to /login. */
export function RequireSession({
  loadingLabel,
  children,
}: RequireSessionProps) {
  const router = useRouter();
  const { t } = useLanguage();
  const state = useSession();
  const { status } = state;

  // Covers arriving signed out, signing out, and an expired session.
  useEffect(() => {
    if (status === "anonymous") router.replace("/login");
  }, [status, router]);

  if (state.status === "authenticated") return children(state);

  return (
    <div className="mx-auto max-w-5xl px-4 py-8 sm:py-12">
      {status === "error" ? (
        <div className={card}>
          <FormAlert message={t.auth.sessionUnavailable} />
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
        <div className="h-7 w-1/2 rounded bg-stone-200" />
        <div className="h-16 w-full rounded-lg bg-stone-200" />
        <div className="h-16 w-full rounded-lg bg-stone-200" />
      </div>
    </div>
  );
}
