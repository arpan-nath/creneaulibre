"use client";

import Link from "next/link";
import type { ReactNode } from "react";
import { useLanguage } from "@/i18n/LanguageProvider";
import type { Session } from "@/lib/session";
import type { UserRole } from "@/types/api";
import { Badge } from "./shared";

const PAGES = [
  { id: "team", href: "/dashboard/team" },
  { id: "calendar", href: "/dashboard/calendar" },
  { id: "billing", href: "/dashboard/billing" },
] as const;

export type SubPage = (typeof PAGES)[number]["id"];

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

/** Links to the dashboard sub-pages, the same on every page. */
export function DashboardNav({ current }: { current?: SubPage }) {
  const { t } = useLanguage();
  return (
    <nav aria-label={t.nav.label} className="mb-6">
      <ul className="grid grid-cols-3 gap-2 sm:flex">
        {PAGES.map(({ id, href }) => (
          <li key={id}>
            <Link
              href={href}
              aria-current={id === current ? "page" : undefined}
              className="flex min-h-11 items-center justify-center rounded-lg border border-stone-400 bg-white px-1 py-2 text-center text-sm font-semibold text-stone-800 hover:bg-stone-100 aria-[current=page]:border-teal-800 aria-[current=page]:bg-teal-50 aria-[current=page]:text-teal-900 sm:px-4"
            >
              {t.nav[id]}
            </Link>
          </li>
        ))}
      </ul>
    </nav>
  );
}

/** Top of a dashboard sub-page: way back, title, role and navigation. */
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
  const { t } = useLanguage();
  return (
    <>
      <Link
        href="/dashboard"
        className="inline-flex min-h-11 items-center font-semibold text-teal-800 underline underline-offset-4"
      >
        {t.nav.back}
      </Link>
      <div className="mt-2 mb-6 flex flex-wrap items-end justify-between gap-4">
        <div className="min-w-0">
          <h1 className="text-3xl font-bold tracking-tight">{title}</h1>
          <p className="mt-1 break-words text-stone-700">
            {session.clinicName} <RoleBadge role={session.role} />
          </p>
        </div>
        {children}
      </div>
      <DashboardNav current={page} />
    </>
  );
}
