"use client";

import Link from "next/link";
import type { ReactNode } from "react";
import { useLanguage } from "@/i18n/LanguageProvider";
import type { Session } from "@/lib/session";
import type { UserRole } from "@/types/api";
import { Badge } from "./shared";

const PAGES = [
  { id: "overview", href: "/dashboard" },
  { id: "team", href: "/dashboard/team" },
  { id: "calendar", href: "/dashboard/calendar" },
  { id: "billing", href: "/dashboard/billing" },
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

/** Links to the pages of the clinic, the same on every one of them. */
export function DashboardNav({ current = "overview" }: { current?: Page }) {
  const { t } = useLanguage();
  return (
    <nav aria-label={t.nav.label} className="mb-6 border-b border-stone-200 sm:mb-8">
      <ul className="-mb-px grid grid-cols-4 sm:flex sm:gap-2">
        {PAGES.map(({ id, href }) => (
          <li key={id}>
            <Link
              href={href}
              aria-current={id === current ? "page" : undefined}
              className="flex min-h-12 items-center justify-center rounded-t-lg border-b-2 border-transparent px-0.5 py-2 text-center text-[0.8125rem] font-semibold text-stone-600 transition-colors hover:border-stone-400 hover:text-stone-900 aria-[current=page]:border-teal-800 aria-[current=page]:text-teal-900 sm:px-4 sm:text-base"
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
      <DashboardNav current={page} />
    </>
  );
}
