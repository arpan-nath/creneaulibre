import type { Metadata } from "next";
import { Header } from "@/components/Header";
import { SessionProvider } from "@/components/SessionProvider";
import { LanguageProvider } from "@/i18n/LanguageProvider";
import "./globals.css";

export const metadata: Metadata = {
  title: {
    default: "CréneauLibre | Vos rendez-vous annulés trouvent preneur",
    template: "%s | CréneauLibre",
  },
  description:
    "CréneauLibre propose automatiquement les rendez-vous annulés à la liste d'attente de votre clinique, par SMS ou courriel.",
};

export default function RootLayout({ children }: LayoutProps<"/">) {
  return (
    <html lang="fr">
      <body className="flex min-h-dvh flex-col bg-stone-50 text-stone-900 antialiased">
        <LanguageProvider>
          <SessionProvider>
            <Header />
            <main className="flex-1">{children}</main>
          </SessionProvider>
        </LanguageProvider>
      </body>
    </html>
  );
}
