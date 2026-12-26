"use client";

import Link from "next/link";
import type { ReactNode } from "react";
import { useLanguage } from "@/i18n/LanguageProvider";
import type { Session } from "@/lib/session";
import type { UserRole } from "@/types/api";
import { Badge } from "./shared";

const PAGES = [
  { id: "overview", href: "/dashboard", ownerOnly: false },
  { id: "team", href: "/dashboard/team", ownerOnly: false },
  { id: "calendar", href: "/dashboard/calendar", ownerOnly: false },
  { id: "billing", href: "/dashboard/billing", ownerOnly: false },
  { id: "audit", href: "/dashboard/audit", ownerOnly: true },
] as const;

type Page = (typeof PAGES)[number]["id"];

export type SubPage = Exclude<Page, "overview">;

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

/**
 * Links to the pages of the clinic that this role can open, the same on every
 * one of them.
 */
export function DashboardNav({
  role,
  current = "overview",
}: {
  role: UserRole;
  current?: Page;
}) {
  const { t } = useLanguage();
  const owner = role === "OWNER";
  const pages = PAGES.filter(({ ownerOnly }) => owner || !ownerOnly);
  return (
    <nav aria-label={t.nav.label} className="mb-6 border-b border-stone-200 sm:mb-8">
      {/* On a phone, the owner's five links do not fit on one row: they wrap
          on two rather than hide behind a horizontal scroll. */}
      <ul
        className={`-mb-px grid ${owner ? "grid-cols-3" : "grid-cols-4"} sm:flex sm:gap-2`}
      >
        {pages.map(({ id, href }) => (
          <li key={id}>
            <Link
              href={href}
              aria-current={id === current ? "page" : undefined}
              className="flex min-h-12 items-center justify-center rounded-t-lg border-b-2 border-transparent px-0.5 py-2 text-center text-[0.8125rem] font-semibold text-stone-600 transition-colors hover:border-stone-400 hover:text-stone-900 aria-[current=page]:border-teal-800 aria-[current=page]:text-teal-900 sm:px-3 sm:text-base md:px-4"
            >
              {t.nav[id]}
            </Link>
          </li>
        ))}
      </ul>
    </nav>
  );
}

/** Top of a dashboard sub-page: title, clinic, role and navigation. */
export function SubPageHeader({
  page,
  title,
  session,
  children,
}: {
  page: SubPage;
  title: string;
  session: Session;
  /** Page-level action, such as a refresh button. */
  children?: ReactNode;
}) {
  return (
    <>
      <div className="mb-6 flex flex-wrap items-end justify-between gap-4">
        <div className="min-w-0">
          <h1 className="text-3xl font-bold tracking-tight">{title}</h1>
          <p className="mt-1.5 text-lg font-medium break-words text-stone-800">
            {session.clinicName} <RoleBadge role={session.role} />
          </p>
        </div>
        {children}
      </div>
      <DashboardNav role={session.role} current={page} />
    </>
  );
}
