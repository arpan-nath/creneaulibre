"use client";

import Link from "next/link";
import type { ReactNode } from "react";
import { useLanguage } from "@/i18n/LanguageProvider";
import { signOut, type Session } from "@/lib/session";
import type { UserRole } from "@/types/api";
import { secondaryButton } from "../styles";
import {
  managementItems,
  SCHEDULE,
  SERVICES,
  useDestination,
  WAITLIST,
} from "./navigation";
import { Badge, fill, useAction } from "./shared";
import { useWaitlistCount } from "./WaitlistCount";

export function RoleBadge({ role }: { role: UserRole }) {
  const { t } = useLanguage();
  const owner = role === "OWNER";
  return (
    <span className="inline-block align-middle">
      <span className="sr-only">{t.nav.role} </span>
      <Badge
        tone={owner ? "neutral" : "muted"}
        label={owner ? t.nav.roleOwner : t.nav.roleStaff}
      />
    </span>
  );
}

/** Desktop navigation, with the account at the bottom. */
export function DashboardSidebar({ session }: { session: Session }) {
  const { t } = useLanguage();
  const destination = useDestination();
  const count = useWaitlistCount(session.clinicId);
  // The QR code has no item of its own here: it belongs to the waitlist.
  const current = destination === "qr" ? "waitlist" : destination;

  const groups = [
    {
      id: "nav-daily",
      label: t.nav.daily,
      items: [SCHEDULE, WAITLIST, SERVICES],
    },
    {
      id: "nav-management",
      label: t.nav.management,
      items: managementItems(session.role),
    },
  ];

  return (
    <div className="flex min-h-full flex-col justify-between gap-8 px-4 py-6">
      <nav aria-label={t.nav.label} className="space-y-6">
        {groups.map(({ id, label, items }) => (
          <div key={id}>
            <p id={id} className="px-3 pb-1.5 text-[0.8125rem] text-stone-600">
              {label}
            </p>
            <ul aria-labelledby={id} className="space-y-0.5">
              {items.map((item) => (
                <li key={item.id}>
                  <Link
                    href={item.href}
                    aria-current={item.id === current ? "page" : undefined}
                    className={navLink}
                  >
                    {t.nav[item.label]}
                    {item.id === "waitlist" && count !== null && count > 0 && (
                      <WaitlistBadge count={count} />
                    )}
                  </Link>
                </li>
              ))}
            </ul>
          </div>
        ))}
      </nav>
      <AccountCard session={session} />
    </div>
  );
}

export const navLink =
  "flex min-h-11 items-center justify-between gap-3 rounded-xl px-3 py-2 font-semibold text-stone-800 transition-colors hover:bg-stone-200/60 aria-[current=page]:bg-teal-800 aria-[current=page]:text-white";

export function WaitlistBadge({
  count,
  className = "",
}: {
  count: number;
  className?: string;
}) {
  const { t } = useLanguage();
  return (
    <>
      <span aria-hidden="true" className={`tabular-nums ${className}`}>
        {count}
      </span>
      <span className="sr-only">, {fill(t.nav.waitlistCount, { count })}</span>
    </>
  );
}

/** Who is signed in, and the way out. */
export function AccountCard({ session }: { session: Session }) {
  const { t } = useLanguage();
  const d = t.dashboard;
  const { pending, run } = useAction();
  return (
    <div>
      <div className="rounded-xl border border-stone-300 bg-white p-3">
        <p className="text-sm font-semibold break-words">
          {session.clinicName}
        </p>
        <p className="mt-1.5">
          <RoleBadge role={session.role} />
        </p>
        <p className="mt-1.5 text-xs text-stone-600">
          <span className="sr-only">{d.signedInAs} </span>
          <span className="break-all">{session.email}</span>
        </p>
      </div>
      <button
        type="button"
        disabled={pending}
        onClick={() => void run(signOut)}
        className={`${secondaryButton} mt-3 w-full`}
      >
        {pending ? d.loggingOut : d.logout}
      </button>
    </div>
  );
}

/** Top of a dashboard page: title, clinic and action. */
export function PageHeader({
  title,
  session,
  children,
}: {
  title: string;
  session: Session;
  /** Page-level action, such as a refresh button. */
  children?: ReactNode;
}) {
  return (
    <div className="mb-4 flex items-center justify-between gap-3 sm:mb-6 sm:gap-4">
      <div className="min-w-0">
        <h1 className="text-2xl font-bold tracking-tight sm:text-3xl">
          {title}
        </h1>
        {/* On desktop, the sidebar already says it. */}
        <p className="mt-0.5 text-sm break-words text-stone-700 lg:hidden">
          {session.clinicName}
        </p>
      </div>
      {children && <div className="shrink-0">{children}</div>}
    </div>
  );
}
