import type { Metadata } from "next";
import { Suspense } from "react";
import { Unsubscribe, UnsubscribeLoading } from "@/components/Unsubscribe";

export const metadata: Metadata = {
  title: "Désinscription",
  // An email unsubscription is about one clinic.
  description:
    "Ne plus recevoir de courriels de votre établissement au sujet des places libérées.",
  // Personal link: it must not be indexed.
  robots: { index: false, follow: false },
};

export default function UnsubscribePage({
  params,
}: PageProps<"/unsubscribe/[token]">) {
  return (
    <Suspense fallback={<UnsubscribeLoading />}>
      {params.then(({ token }) => (
        // Next gives the encoded segment; the API client encodes it again.
        <Unsubscribe key={token} token={decodeURIComponent(token)} />
      ))}
    </Suspense>
  );
}
