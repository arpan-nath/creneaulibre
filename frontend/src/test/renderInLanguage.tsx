import { fireEvent, render, screen } from "@testing-library/react";
import type { ComponentType, ReactNode } from "react";
import SiteLayout from "@/app/(site)/layout";
import type { Lang } from "@/i18n/dictionaries";
import { LanguageProvider } from "@/i18n/LanguageProvider";

/** Renders in a real layout, and picks the language with its switcher. */
export function renderInLanguage(
  lang: Lang,
  ui: ReactNode,
  Layout: ComponentType<{ children: ReactNode }> = SiteLayout,
) {
  render(
    <LanguageProvider>
      <Layout>{ui}</Layout>
    </LanguageProvider>,
  );
  fireEvent.click(
    screen.getByRole("button", {
      name: lang === "fr" ? "FR, français" : "EN, English",
    }),
  );
}
