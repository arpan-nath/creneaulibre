import type { Metadata } from "next";
import { AuthForm } from "@/components/AuthForm";

export const metadata: Metadata = {
  title: "Espace clinique",
  description:
    "Connectez-vous à CréneauLibre ou créez le compte de votre clinique.",
};

export default function LoginPage() {
  return <AuthForm />;
}
