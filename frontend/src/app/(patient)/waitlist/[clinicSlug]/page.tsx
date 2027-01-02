import type { Metadata } from "next";
import { Suspense } from "react";
import {
  PublicWaitlistForm,
  WaitlistLoading,
} from "@/components/PublicWaitlistForm";

export const metadata: Metadata = {
  title: "Liste d'attente",
  description:
    "Inscrivez-vous à la liste d'attente de votre établissement et recevez une alerte dès qu'un rendez-vous se libère.",
};

export default function WaitlistPage({
  params,
}: PageProps<"/waitlist/[clinicSlug]">) {
  return (
    <Suspense fallback={<WaitlistLoading />}>
      {params.then(({ clinicSlug }) => (
        // Next fournit le segment encodé ; le client API l'encode à son tour.
        <PublicWaitlistForm
          key={clinicSlug}
          clinicSlug={decodeURIComponent(clinicSlug)}
        />
      ))}
    </Suspense>
  );
}
