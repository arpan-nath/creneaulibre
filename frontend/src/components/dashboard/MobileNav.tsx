"use client";

import Link from "next/link";
import {
  useEffect,
  useId,
  useLayoutEffect,
  useRef,
  useState,
  type KeyboardEvent,
  type ReactNode,
  type RefObject,
} from "react";
import { useLanguage } from "@/i18n/LanguageProvider";
import type { Session } from "@/lib/session";
import { secondaryButton } from "../styles";
import { AccountCard, navLink, WaitlistBadge } from "./DashboardNav";
import {
  managementItems,
  QR,
  SCHEDULE,
  SERVICES,
  useDestination,
  WAITLIST,
  type Destination,
} from "./navigation";
import { useWaitlistCount } from "./WaitlistCount";

const ICONS = {
  schedule: "M4 6h16v14H4zM4 10h16M8 3v4M16 3v4",
  waitlist:
    "M9 11a3.5 3.5 0 1 0 0-7 3.5 3.5 0 0 0 0 7M3 20c0-3.5 2.5-6 6-6s6 2.5 6 6M16 4.5a3.5 3.5 0 0 1 0 6.5M18 14.5c2 .8 3 2.8 3 5.5",
  qr: "M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h2v2h-2zM18 18h2v2h-2z",
  more: "M4 7h16M4 12h16M4 17h16",
};

const barItem =
  "relative flex min-h-15 w-full flex-col items-center justify-center gap-0.5 rounded-lg text-[0.8125rem] font-semibold text-stone-600 aria-[current]:text-teal-800";

/** Bottom bar of small screens. The other pages are in its "More" menu. */
export function MobileNav({ session }: { session: Session }) {
  const { t } = useLanguage();
  const current = useDestination();
  const count = useWaitlistCount(session.clinicId);
  const [open, setOpen] = useState(false);
  const [shownFor, setShownFor] = useState(current);
  const triggerRef = useRef<HTMLButtonElement>(null);
  const menuId = useId();

  // Any navigation closes the menu, including the browser's Back button.
  if (shownFor !== current) {
    setShownFor(current);
    setOpen(false);
  }
  // Next keeps the layout mounted when leaving it: do not come back to a menu.
  useLayoutEffect(() => () => setOpen(false), []);

  const inMenu =
    current !== null &&
    current !== "schedule" &&
    current !== "waitlist" &&
    current !== "qr";

  return (
    <div className="lg:hidden print:hidden">
      <nav
        aria-label={t.nav.mobileLabel}
        className="fixed inset-x-0 bottom-0 z-30 border-t border-stone-300 bg-white px-2 pt-1 pb-[calc(0.25rem+env(safe-area-inset-bottom))]"
      >
        <ul className="mx-auto grid max-w-lg grid-cols-4">
          <li>
            <Link
              href={SCHEDULE.href}
              aria-current={current === "schedule" ? "page" : undefined}
              className={barItem}
            >
              <Icon path={ICONS.schedule} />
              {t.nav.schedule}
            </Link>
          </li>
          <li>
            <Link
              href={WAITLIST.href}
              aria-current={current === "waitlist" ? "page" : undefined}
              className={barItem}
            >
              <Icon path={ICONS.waitlist} />
              {t.nav.waitlistShort}
              {count !== null && count > 0 && (
                <WaitlistBadge
                  count={count}
                  className="absolute top-1 left-[calc(50%+0.5rem)] min-w-4.5 rounded-full bg-teal-800 px-1 text-center text-[0.6875rem] leading-4.5 text-white"
                />
              )}
            </Link>
          </li>
          <li>
            <Link
              href={QR.href}
              aria-current={current === "qr" ? "page" : undefined}
              className={barItem}
            >
              <Icon path={ICONS.qr} />
              {t.nav.qr}
            </Link>
          </li>
          <li>
            <button
              ref={triggerRef}
              type="button"
              aria-haspopup="dialog"
              aria-expanded={open}
              aria-controls={open ? menuId : undefined}
              aria-current={inMenu ? "true" : undefined}
              onClick={() => setOpen(true)}
              className={barItem}
            >
              <Icon path={ICONS.more} />
              {t.nav.more}
            </button>
          </li>
        </ul>
      </nav>
      {open && (
        <MoreMenu
          id={menuId}
          session={session}
          current={current}
          triggerRef={triggerRef}
          onClose={() => setOpen(false)}
        />
      )}
    </div>
  );
}

/** Mounted while open: takes the focus, then gives it back to the trigger. */
function MoreMenu({
  id,
  session,
  current,
  triggerRef,
  onClose,
}: {
  id: string;
  session: Session;
  current: Destination | null;
  triggerRef: RefObject<HTMLButtonElement | null>;
  onClose: () => void;
}) {
  const { t } = useLanguage();
  const panelRef = useRef<HTMLDivElement>(null);
  const titleId = useId();

  useEffect(() => {
    const trigger = triggerRef.current;
    panelRef.current?.focus();
    return () => trigger?.focus();
  }, [triggerRef]);

  // The page behind must not scroll. The cleanup covers every way out: closing,
  // navigating, signing out, and Next hiding the dashboard after leaving it.
  useLayoutEffect(() => {
    const { style } = document.body;
    const previous = style.overflow;
    style.overflow = "hidden";
    return () => {
      style.overflow = previous;
    };
  }, []);

  // The bar and its menu are hidden from the `lg` breakpoint: do not leave the
  // page locked behind an invisible menu, e.g. after rotating a tablet.
  useEffect(() => {
    const desktop = window.matchMedia("(min-width: 64rem)");
    const closeOnDesktop = () => {
      if (desktop.matches) onClose();
    };
    desktop.addEventListener("change", closeOnDesktop);
    return () => desktop.removeEventListener("change", closeOnDesktop);
  }, [onClose]);

  function handleKeyDown(event: KeyboardEvent<HTMLDivElement>) {
    if (event.key === "Escape") {
      event.preventDefault();
      onClose();
      return;
    }
    if (event.key !== "Tab") return;
    // Keeps the focus inside the dialog.
    const targets = event.currentTarget.querySelectorAll<HTMLElement>(
      ":is(a[href], button:not(:disabled))",
    );
    const first = targets[0];
    const last = targets[targets.length - 1];
    const active = document.activeElement;
    if (event.shiftKey && (active === first || active === event.currentTarget)) {
      event.preventDefault();
      last.focus();
    } else if (!event.shiftKey && active === last) {
      event.preventDefault();
      first.focus();
    }
  }

  return (
    <div className="fixed inset-0 z-40 flex flex-col justify-end">
      <div
        data-testid="more-backdrop"
        aria-hidden="true"
        onClick={onClose}
        className="absolute inset-0 touch-none bg-stone-950/40"
      />
      <div
        ref={panelRef}
        id={id}
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        tabIndex={-1}
        onKeyDown={handleKeyDown}
        className="relative max-h-[85dvh] overflow-y-auto overscroll-contain rounded-t-2xl bg-white px-4 pt-4 pb-[calc(1rem+env(safe-area-inset-bottom))] shadow-lifted outline-none"
      >
        <div className="mb-2 flex items-center justify-between gap-3">
          <h2 id={titleId} className="px-3 text-lg font-semibold tracking-tight">
            {t.nav.more}
          </h2>
          <button type="button" onClick={onClose} className={secondaryButton}>
            {t.nav.close}
          </button>
        </div>
        <nav aria-label={t.nav.moreLabel}>
          <ul className="space-y-0.5">
            {[SERVICES, ...managementItems(session.role)].map((item) => (
              <li key={item.id}>
                <Link
                  href={item.href}
                  aria-current={item.id === current ? "page" : undefined}
                  onClick={onClose}
                  className={navLink}
                >
                  {t.nav[item.label]}
                </Link>
              </li>
            ))}
          </ul>
        </nav>
        <div className="mt-4">
          <AccountCard session={session} />
        </div>
      </div>
    </div>
  );
}

function Icon({ path }: { path: string }): ReactNode {
  return (
    <svg
      aria-hidden="true"
      viewBox="0 0 24 24"
      className="size-5.5"
      fill="none"
      stroke="currentColor"
      strokeWidth="2"
      strokeLinecap="round"
      strokeLinejoin="round"
    >
      <path d={path} />
    </svg>
  );
}
