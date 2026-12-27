import type { Metadata } from "next";
import { PrivacyContent } from "@/components/legal/PrivacyContent";

export const metadata: Metadata = {
  title: "Politique de confidentialité",
  description:
    "Quels renseignements personnels CréneauLibre recueille, pourquoi, avec quels fournisseurs, et comment exercer vos droits.",
};

export default function PrivacyPage() {
  return <PrivacyContent />;
}
