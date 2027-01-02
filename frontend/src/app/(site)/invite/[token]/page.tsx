import type { Metadata } from "next";
import { Suspense } from "react";
import {
  AcceptInvitation,
  InvitationLoading,
} from "@/components/AcceptInvitation";

export const metadata: Metadata = {
  title: "Rejoindre une équipe",
  description:
    "Créez votre compte pour rejoindre l'équipe de votre établissement sur CréneauLibre.",
  // Personal link: it must not be indexed.
  robots: { index: false, follow: false },
};

export default function InvitePage({ params }: PageProps<"/invite/[token]">) {
  return (
    <Suspense fallback={<InvitationLoading />}>
      {params.then(({ token }) => (
        // Next provides the encoded segment; the API client encodes it again.
        <AcceptInvitation key={token} token={decodeURIComponent(token)} />
      ))}
    </Suspense>
  );
}
