import { usePathname, useSearchParams } from "next/navigation";
import type { Dictionary } from "@/i18n/dictionaries";
import type { UserRole } from "@/types/api";

/** Views of /dashboard, chosen by its `tab` parameter. */
export type View = "schedule" | "waitlist" | "services" | "qr";

/** Everything the navigation can show as the current item. */
export type Destination = View | "calendar" | "team" | "billing" | "audit";

export interface NavItem {
  id: Destination;
  href: string;
  label: keyof Dictionary["nav"];
  ownerOnly?: boolean;
}

export const SCHEDULE: NavItem = {
  id: "schedule",
  href: "/dashboard",
  label: "schedule",
};
export const WAITLIST: NavItem = {
  id: "waitlist",
  href: "/dashboard?tab=waitlist",
  label: "waitlist",
};
export const SERVICES: NavItem = {
  id: "services",
  href: "/dashboard?tab=services",
  label: "services",
};
export const QR: NavItem = {
  id: "qr",
  href: "/dashboard?tab=qr",
  label: "qr",
};

const MANAGEMENT: readonly NavItem[] = [
  { id: "calendar", href: "/dashboard/calendar", label: "calendar" },
  { id: "team", href: "/dashboard/team", label: "team" },
  { id: "billing", href: "/dashboard/billing", label: "billing" },
  { id: "audit", href: "/dashboard/audit", label: "audit", ownerOnly: true },
];

/** Management pages that this role can open. */
export function managementItems(role: UserRole): NavItem[] {
  return MANAGEMENT.filter(({ ownerOnly }) => !ownerOnly || role === "OWNER");
}

/** An unknown tab falls back to the schedule. */
export function toView(tab: string | null): View {
  return tab === "waitlist" || tab === "services" || tab === "qr"
    ? tab
    : "schedule";
}

/** Must be called under a Suspense boundary, like useSearchParams. */
export function useDashboardView(): View {
  return toView(useSearchParams().get("tab"));
}

/** Current item of the navigation. Needs a Suspense boundary as well. */
export function useDestination(): Destination | null {
  const pathname = usePathname();
  const view = useDashboardView();
  if (pathname === "/dashboard") return view;
  return MANAGEMENT.find(({ href }) => href === pathname)?.id ?? null;
}
