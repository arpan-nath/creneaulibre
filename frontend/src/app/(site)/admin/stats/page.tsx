import type { Metadata } from "next";
import { AdminStats } from "@/components/admin/AdminStats";

/**
 * Reached by its URL only: nothing links to it. No title of its own: the
 * default one, until the API confirms an admin.
 */
export const metadata: Metadata = {
  robots: { index: false, follow: false },
};

export default function AdminStatsPage() {
  return <AdminStats />;
}
