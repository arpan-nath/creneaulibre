import type { Metadata } from "next";
import { Suspense } from "react";
import { AuthForm, AuthLoading } from "@/components/AuthForm";

export const metadata: Metadata = {
  title: "Espace clinique",
  description:
    "Connectez-vous à CréneauLibre ou créez le compte de votre clinique.",
};

export default function LoginPage() {
  return (
    // AuthForm reads ?mode=register, which is unknown while prerendering.
    <Suspense fallback={<AuthLoading />}>
      <AuthForm />
    </Suspense>
  );
}
