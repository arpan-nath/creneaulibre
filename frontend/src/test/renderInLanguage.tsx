import { fireEvent, render, screen } from "@testing-library/react";
import type { ReactNode } from "react";
import { Header } from "@/components/Header";
import type { Lang } from "@/i18n/dictionaries";
import { LanguageProvider } from "@/i18n/LanguageProvider";

/** Renders under the real header, and picks the language with its switcher. */
export function renderInLanguage(lang: Lang, ui: ReactNode) {
  render(
    <LanguageProvider>
      <Header />
      {ui}
    </LanguageProvider>,
  );
  fireEvent.click(
    screen.getByRole("button", {
      name: lang === "fr" ? "FR, français" : "EN, English",
    }),
  );
}
