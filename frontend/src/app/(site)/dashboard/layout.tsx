import type { ReactNode } from "react";
import { DashboardShell } from "@/components/dashboard/DashboardShell";

/** Kept across the dashboard routes, so the navigation never reloads. */
export default function DashboardLayout({ children }: { children: ReactNode }) {
  return <DashboardShell>{children}</DashboardShell>;
}
