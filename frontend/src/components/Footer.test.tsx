import { screen, within } from "@testing-library/react";
import { renderToStaticMarkup } from "react-dom/server";
import { expect, it } from "vitest";
import SiteLayout from "@/app/(site)/layout";
import RootLayout from "@/app/layout";
import { renderInLanguage } from "@/test/renderInLanguage";
import { Footer } from "./Footer";

it.each([
  {
    lang: "fr",
    label: "Pied de page",
    tagline:
      "Gestion de liste d'attente et alertes de créneaux annulés pour cliniques et salons.",
    privacy: "Politique de confidentialité",
    terms: "Conditions d'utilisation",
  },
  {
    lang: "en",
    label: "Footer",
    tagline:
      "Waitlist management and cancelled-slot alerts for clinics and salons.",
    privacy: "Privacy Policy",
    terms: "Terms of Service",
  },
] as const)("shows the brand, legal and contact links ($lang)", (expected) => {
  renderInLanguage(expected.lang, <Footer />);
  const root = screen.getByRole("contentinfo", { name: expected.label });
  const footer = within(root);

  // The brand is split in two colours.
  expect(
    footer.getByText((_, element) => element?.textContent === "CréneauLibre"),
  ).toBeVisible();
  expect(footer.getByText(expected.tagline)).toBeVisible();
  expect(footer.getByRole("link", { name: expected.privacy })).toHaveAttribute(
    "href",
    "/privacy",
  );
  expect(footer.getByRole("link", { name: expected.terms })).toHaveAttribute(
    "href",
    "/terms",
  );
  expect(
    footer.getByRole("link", { name: "arpan@creneaulibre.ca" }),
  ).toHaveAttribute("href", "mailto:arpan@creneaulibre.ca");
  expect(footer.getByText("© 2026 CréneauLibre")).toBeVisible();
  expect(root).toHaveClass("print:hidden");
});

it("follows the main content in the root layout, once", () => {
  const html = renderToStaticMarkup(
    <RootLayout params={Promise.resolve({})}>
      <SiteLayout>Contenu</SiteLayout>
    </RootLayout>,
  );
  expect(html).toMatch(/Contenu<\/main><footer[^>]*>/);
  expect(html.match(/<footer/g)).toHaveLength(1);
});
