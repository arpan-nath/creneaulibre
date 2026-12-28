import type { Metadata, Viewport } from "next";
import { Footer } from "@/components/Footer";
import { SessionProvider } from "@/components/SessionProvider";
import { LanguageProvider } from "@/i18n/LanguageProvider";
import "./globals.css";

export const metadata: Metadata = {
  title: {
    default: "CréneauLibre | Vos rendez-vous annulés trouvent preneur",
    template: "%s | CréneauLibre",
  },
  description:
    "CréneauLibre propose automatiquement les rendez-vous annulés à la liste d'attente de votre clinique ou de votre salon, par SMS ou courriel.",
};

// Next merges this with its defaults (width=device-width, initial-scale=1).
// "cover" makes env(safe-area-inset-*) non-zero on iPhone.
export const viewport: Viewport = { viewportFit: "cover" };

export default function RootLayout({ children }: LayoutProps<"/">) {
  return (
    <html lang="fr">
      <body className="flex min-h-dvh flex-col bg-canvas text-stone-900 antialiased print:block print:min-h-0">
        <LanguageProvider>
          <SessionProvider>
            {/* Each route group brings its own header and main element. */}
            {children}
            <Footer />
          </SessionProvider>
        </LanguageProvider>
      </body>
    </html>
  );
}
