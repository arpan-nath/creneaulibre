"use client";

import { usePathname, useSearchParams } from "next/navigation";
import { useEffect, useRef } from "react";
import { toView } from "@/components/dashboard/navigation";
import type { Dictionary } from "@/i18n/dictionaries";
import { useLanguage } from "@/i18n/LanguageProvider";
import { useAdminStatsShown } from "@/lib/adminStatsTitle";
import { useNotFoundShown } from "@/lib/notFoundPage";
import { MAIN_ID } from "./PageMain";

const BRAND = "CréneauLibre";

/** Name of each page, in the terms of the dictionary. */
export function pageTitle(
  pathname: string,
  tab: string | null,
  t: Dictionary,
  /** The stats are on screen, which the API only allows to an admin. */
  adminStatsShown = false,
): string {
  const titles = t.titles;
  const name = (() => {
    switch (pathname) {
      case "/":
        return null;
      case "/login":
        return titles.login;
      case "/privacy":
        return titles.privacy;
      case "/terms":
        return titles.terms;
      case "/admin/stats":
        return adminStatsShown ? t.adminStats.title : null;
      case "/dashboard":
        return t.nav[toView(tab)];
      case "/dashboard/team":
        return t.nav.team;
      case "/dashboard/calendar":
        return t.nav.calendar;
      case "/dashboard/billing":
        return t.nav.billing;
      case "/dashboard/audit":
        return t.nav.audit;
    }
    if (pathname.startsWith("/claim/")) return titles.claim;
    if (pathname.startsWith("/waitlist/")) return titles.waitlist;
    if (pathname.startsWith("/unsubscribe/")) return titles.unsubscribe;
    if (pathname.startsWith("/invite/")) return titles.invite;
    return titles.notFound;
  })();
  return name ? `${name} | ${BRAND}` : `${BRAND} | ${titles.home}`;
}

/**
 * What a full page load would do and a client-side navigation does not: a title
 * in the language of the visitor, and the focus on the new page.
 * Needs a Suspense boundary, like usePathname.
 */
export function RouteEffects() {
  const { t } = useLanguage();
  const pathname = usePathname();
  const tab = useSearchParams().get("tab");
  // A page can turn out not to exist once its data is read.
  const notFound = useNotFoundShown();
  const adminStatsShown = useAdminStatsShown();
  const title = notFound
    ? `${t.titles.notFound} | ${BRAND}`
    : pageTitle(pathname, tab, t, adminStatsShown);
  const previousRef = useRef(pathname);

  useEffect(() => {
    const apply = () => {
      if (document.title !== title) document.title = title;
    };
    apply();
    // Next writes the French title of the metadata, possibly after this effect.
    const observer = new MutationObserver(apply);
    observer.observe(document.head, {
      childList: true,
      characterData: true,
      subtree: true,
    });
    return () => observer.disconnect();
  }, [title]);

  useEffect(() => {
    if (previousRef.current === pathname) return;
    previousRef.current = pathname;
    const main = document.getElementById(MAIN_ID);
    const active = document.activeElement;
    // The page took the focus by itself, or the link used is still there, as in
    // the navigation of the dashboard.
    if (main?.contains(active) && active?.getClientRects().length) return;
    main?.focus({ preventScroll: true });
  }, [pathname]);

  return null;
}
