import type { Metadata } from "next";
import { Suspense } from "react";
import { Dashboard, DashboardLoading } from "@/components/dashboard/Dashboard";

export const metadata: Metadata = {
  title: "Tableau de bord",
  description:
    "Gérez les créneaux, la liste d'attente et les services de votre établissement.",
  robots: { index: false, follow: false },
};

export default function DashboardPage() {
  return (
    // The view depends on the search params, unknown while prerendering.
    <Suspense fallback={<DashboardLoading />}>
      <Dashboard />
    </Suspense>
  );
}
