import type { Metadata, Viewport } from "next";
import { Suspense } from "react";
import { Footer } from "@/components/Footer";
import { RouteEffects } from "@/components/RouteEffects";
import { SessionProvider } from "@/components/SessionProvider";
import { SkipLink } from "@/components/SkipLink";
import { LanguageProvider } from "@/i18n/LanguageProvider";
import { THEME_SCRIPT } from "@/lib/theme";
import "./globals.css";

export const metadata: Metadata = {
  // Production address, see docs/DEPLOYMENT.md: link previews need full URLs.
  metadataBase: new URL("https://creneaulibre.ca"),
  title: {
    default: "CréneauLibre | Vos rendez-vous annulés trouvent preneur",
    template: "%s | CréneauLibre",
  },
  description:
    "CréneauLibre propose automatiquement les rendez-vous annulés à la liste d'attente de votre clinique ou de votre salon, par SMS ou courriel.",
  openGraph: { type: "website", siteName: "CréneauLibre", locale: "fr_CA" },
  twitter: { card: "summary_large_image" },
};

// Next merges this with its defaults (width=device-width, initial-scale=1).
// "cover" makes env(safe-area-inset-*) non-zero on iPhone.
export const viewport: Viewport = { viewportFit: "cover" };

export default function RootLayout({ children }: LayoutProps<"/">) {
  return (
    // The script sets data-theme before React hydrates the page.
    <html lang="fr" suppressHydrationWarning>
      <head>
        <script dangerouslySetInnerHTML={{ __html: THEME_SCRIPT }} />
      </head>
      <body className="flex min-h-dvh flex-col bg-canvas text-stone-900 antialiased print:block print:min-h-0">
        <LanguageProvider>
          <SkipLink />
          <Suspense>
            <RouteEffects />
          </Suspense>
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
