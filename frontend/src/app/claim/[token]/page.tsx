import type { Metadata } from "next";
import { Suspense } from "react";
import { ClaimLoading, ClaimOffer } from "@/components/ClaimOffer";

export const metadata: Metadata = {
  title: "Réclamer un créneau",
  description:
    "Un rendez-vous s'est libéré : consultez les détails et réclamez le créneau en un clic.",
  // Lien personnel : il ne doit pas être indexé.
  robots: { index: false, follow: false },
};

export default function ClaimPage({ params }: PageProps<"/claim/[token]">) {
  return (
    <Suspense fallback={<ClaimLoading />}>
      {params.then(({ token }) => (
        // Next fournit le segment encodé ; le client API l'encode à son tour.
        <ClaimOffer key={token} token={decodeURIComponent(token)} />
      ))}
    </Suspense>
  );
}
