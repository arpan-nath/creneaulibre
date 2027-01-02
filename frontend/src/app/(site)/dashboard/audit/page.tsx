import type { Metadata } from "next";
import { AuditLog } from "@/components/audit/AuditLog";

export const metadata: Metadata = {
  title: "Journal d'audit",
  description: "Consultez l'historique des actions faites dans votre établissement.",
  robots: { index: false, follow: false },
};

export default function AuditLogPage() {
  return <AuditLog />;
}
