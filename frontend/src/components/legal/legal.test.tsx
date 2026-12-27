import { screen, within } from "@testing-library/react";
import { expect, it } from "vitest";
import type { Lang } from "@/i18n/dictionaries";
import { renderInLanguage } from "@/test/renderInLanguage";
import { PrivacyContent } from "./PrivacyContent";
import { TermsContent } from "./TermsContent";

const EMAIL = "arpan@creneaulibre.ca";
/** Seven digits or more, whatever separates them. */
const PHONE_NUMBER = /(?:\d[\s\u00a0().-]*){7,}/;

const heading = (name: string, level: number) =>
  screen.getByRole("heading", { name, level });

/** Section under the given heading. */
const section = (title: string) => heading(title, 2).parentElement!;

function expectContactLinks() {
  const links = within(screen.getByRole("article")).getAllByRole("link", {
    name: EMAIL,
  });
  for (const link of links) {
    expect(link).toHaveAttribute("href", `mailto:${EMAIL}`);
  }
}

const PRIVACY: {
  lang: Lang;
  title: string;
  updated: string;
  sections: [title: string, texts: (string | RegExp)[]][];
}[] = [
  {
    lang: "fr",
    title: "Politique de confidentialité",
    updated: "Dernière mise à jour : décembre 2026",
    sections: [
      [
        "Responsable de la protection des renseignements personnels",
        ["Arpan Nath", EMAIL, "Québec, Canada", "Loi 25"],
      ],
      [
        "Renseignements recueillis",
        ["nom, adresse courriel et rôle", "numéro de téléphone", "consentement explicite"],
      ],
      ["Utilisation des renseignements", ["Nous ne vendons aucun renseignement"]],
      [
        "Fournisseurs de services",
        [
          /Railway – hébergement .* MySQL/,
          "Cloudflare – DNS et acheminement des courriels",
          "Twilio – envoi des SMS",
          "Resend – envoi des courriels transactionnels",
          /Stripe – facturation des cliniques.*jamais conservés par CréneauLibre/,
        ],
      ],
      [
        "Vos droits",
        ["LCAP", "Accès", "Rectification", "Suppression", "Retrait du consentement", "STOP", EMAIL],
      ],
      [
        "Cliniques de démonstration",
        ["supprimées automatiquement après 24 heures"],
      ],
    ],
  },
  {
    lang: "en",
    title: "Privacy Policy",
    updated: "Last updated: December 2026",
    sections: [
      ["Privacy officer", ["Arpan Nath", EMAIL, "Québec, Canada", "Law 25"]],
      [
        "Information we collect",
        ["name, email address and role", "phone number", "explicit consent"],
      ],
      ["How we use it", ["We do not sell any personal information"]],
      [
        "Service providers",
        [
          /Railway – hosting .* MySQL/,
          "Cloudflare – DNS and email routing",
          "Twilio – SMS delivery",
          "Resend – transactional emails",
          /Stripe – clinic billing.*never stored by CréneauLibre/,
        ],
      ],
      [
        "Your rights",
        ["CASL", "Access", "Rectification", "Deletion", "Withdrawal of consent", "STOP", EMAIL],
      ],
      ["Demo clinics", ["automatically deleted after 24 hours"]],
    ],
  },
];

it.each(PRIVACY)("shows the privacy policy ($lang)", (expected) => {
  renderInLanguage(expected.lang, <PrivacyContent />);
  expect(heading(expected.title, 1)).toBeVisible();
  expect(screen.getByText(expected.updated)).toBeVisible();
  for (const [title, texts] of expected.sections) {
    for (const text of texts) expect(section(title)).toHaveTextContent(text);
  }
  expectContactLinks();
  expect(screen.getByRole("article").textContent).not.toMatch(PHONE_NUMBER);
});

const TERMS: typeof PRIVACY = [
  {
    lang: "fr",
    title: "Conditions d'utilisation",
    updated: "Dernière mise à jour : décembre 2026",
    sections: [
      ["Le service", ["liste d'attente", "créneaux annulés"]],
      [
        "Essai gratuit et forfaits",
        [
          "essai gratuit de 14 jours",
          "Forfait Solo – 29 $ CAD / mois",
          "Forfait Clinique – 49 $ CAD / mois",
          "annuler votre abonnement en tout temps dans le portail de facturation Stripe",
        ],
      ],
      [
        "Responsabilités de la clinique",
        ["Loi 25", "LCAP", "consentement valide", "désinscription", "créneaux exacts"],
      ],
      ["Utilisation acceptable", ["pourriels", "illégaux", "abuser"]],
      [
        "Disponibilité et limitation de responsabilité",
        ["« tel quel »", "rendez-vous manqués", "SMS", "dommages indirects"],
      ],
      ["Droit applicable", ["province de Québec, au Canada"]],
      ["Nous joindre", [EMAIL]],
    ],
  },
  {
    lang: "en",
    title: "Terms of Service",
    updated: "Last updated: December 2026",
    sections: [
      ["The service", ["waitlist", "cancelled appointment slot alert"]],
      [
        "Free trial and plans",
        [
          "14-day free trial",
          "Solo plan – $29 CAD / month",
          "Clinic plan (Clinique) – $49 CAD / month",
          "cancel your subscription at any time in the Stripe billing portal",
        ],
      ],
      [
        "Clinic responsibilities",
        ["Law 25", "CASL", "valid consent", "opt-outs", "accurate"],
      ],
      ["Acceptable use", ["spam", "unlawful", "abuse"]],
      [
        "Availability and limitation of liability",
        ["“as is”", "missed bookings", "SMS delays", "indirect damages"],
      ],
      ["Governing law", ["Province of Québec, Canada"]],
      ["Contact us", [EMAIL]],
    ],
  },
];

it.each(TERMS)("shows the terms of service ($lang)", (expected) => {
  renderInLanguage(expected.lang, <TermsContent />);
  expect(heading(expected.title, 1)).toBeVisible();
  expect(screen.getByText(expected.updated)).toBeVisible();
  for (const [title, texts] of expected.sections) {
    for (const text of texts) expect(section(title)).toHaveTextContent(text);
  }
  expectContactLinks();
});
