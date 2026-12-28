"use client";

import { Suspense, useLayoutEffect, type ReactNode } from "react";
import { useSession, type Session } from "@/lib/session";
import { DashboardSidebar } from "./DashboardNav";
import { MobileNav } from "./MobileNav";
import { WaitlistCountLoader, WaitlistCountProvider } from "./WaitlistCount";

/**
 * Navigation around every dashboard page. The pages still protect themselves
 * with RequireSession: until the session is known, the sidebar stays empty.
 */
export function DashboardShell({ children }: { children: ReactNode }) {
  const state = useSession();
  const session = state.status === "authenticated" ? state.session : null;

  return (
    <WaitlistCountProvider>
      <div className="lg:grid lg:min-h-[calc(100dvh-4.5rem)] lg:grid-cols-[15rem_minmax(0,1fr)] print:block print:min-h-0">
        <div className="hidden border-r border-stone-200 lg:block print:hidden">
          {/* 4.5rem: the site header, so that the bottom is always on screen. */}
          <div className="sticky top-0 h-[calc(100dvh-4.5rem)] overflow-y-auto">
            {session && (
              <Suspense>
                <DashboardSidebar session={session} />
              </Suspense>
            )}
          </div>
        </div>
        <div className="min-w-0">{children}</div>
      </div>
      {session && <BottomBar session={session} />}
      {session && (
        <Suspense>
          <WaitlistCountLoader clinicId={session.clinicId} />
        </Suspense>
      )}
    </WaitlistCountProvider>
  );
}

function BottomBar({ session }: { session: Session }) {
  // Reserves room for the bar below the footer (see globals.css). The cleanup
  // also runs when Next hides the dashboard after leaving it.
  useLayoutEffect(() => {
    const root = document.documentElement;
    root.toggleAttribute("data-bottom-bar", true);
    return () => root.removeAttribute("data-bottom-bar");
  }, []);

  return (
    <Suspense>
      <MobileNav session={session} />
    </Suspense>
  );
}
