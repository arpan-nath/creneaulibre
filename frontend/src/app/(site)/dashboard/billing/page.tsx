import type { Metadata } from "next";
import { Suspense } from "react";
import { Billing, BillingLoading } from "@/components/billing/Billing";

export const metadata: Metadata = {
  title: "Facturation",
  description: "Consultez et gérez l'abonnement de votre établissement.",
  robots: { index: false, follow: false },
};

export default function BillingPage() {
  return (
    // Billing reads the search params, which are unknown while prerendering.
    <Suspense fallback={<BillingLoading />}>
      <Billing />
    </Suspense>
  );
}
