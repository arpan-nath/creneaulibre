"use client";

import Link from "next/link";
import { useLanguage } from "@/i18n/LanguageProvider";
import type { Session } from "@/lib/session";
import { isAdminAccount, useVisibleTrialDaysLeft } from "@/lib/subscription";
import { secondaryButton } from "../styles";
import type { MessageKey } from "./shared";

/** Warns that the subscription blocks cancellations, and links to billing. */
export function SubscriptionAlert({
  session,
  paymentRequired,
}: {
  session: Session;
  /** The API refused an action with a 402. */
  paymentRequired: boolean;
}) {
  const { t } = useLanguage();
  const d = t.dashboard;
  const { subscriptionStatus, trialEndsAt } = session;
  const trialDaysLeft = useVisibleTrialDaysLeft(trialEndsAt, session);

  let message: MessageKey | null = null;
  if (isAdminAccount(session)) message = null;
  else if (subscriptionStatus === "PAST_DUE") message = "subscriptionPastDue";
  else if (subscriptionStatus === "CANCELED") message = "subscriptionCanceled";
  else if (subscriptionStatus === "TRIALING" && trialDaysLeft === 0) {
    message = "subscriptionTrialOver";
  } else if (paymentRequired) message = "subscriptionRequired";

  // The container stays in the page so that its content is announced.
  return (
    <div role="alert">
      {message && (
        <div className="mb-6 rounded-2xl border border-amber-300/80 bg-amber-50 p-4 text-amber-950 sm:flex sm:items-center sm:justify-between sm:gap-4">
          <p>{d[message]}</p>
          <Link
            href="/dashboard/billing"
            className={`${secondaryButton} mt-3 w-full shrink-0 sm:mt-0 sm:w-auto`}
          >
            {d.subscriptionLink}
          </Link>
        </div>
      )}
    </div>
  );
}
