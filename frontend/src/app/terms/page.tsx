import type { Metadata } from "next";
import { TermsContent } from "@/components/legal/TermsContent";

export const metadata: Metadata = {
  title: "Conditions d'utilisation",
  description:
    "Les conditions d'utilisation de CréneauLibre : service, essai gratuit, forfaits, responsabilités des cliniques et droit applicable.",
};

export default function TermsPage() {
  return <TermsContent />;
}
