import type { Metadata } from "next";
import { Suspense } from "react";
import { AuthForm, AuthLoading } from "@/components/AuthForm";

export const metadata: Metadata = {
  title: "Espace professionnel",
  description:
    "Connectez-vous à CréneauLibre ou créez le compte de votre établissement.",
};

export default function LoginPage() {
  return (
    // AuthForm reads ?mode=register, which is unknown while prerendering.
    <Suspense fallback={<AuthLoading />}>
      <AuthForm />
    </Suspense>
  );
}
