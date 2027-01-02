import { fireEvent, screen } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { adminDeliveryTexts } from "@/i18n/adminDeliveryStats";
import { dictionaries, type Lang } from "@/i18n/dictionaries";
import {
  ApiError,
  claimOffer,
  getPublicClinic,
  getPublicOffer,
  getUnsubscribe,
  joinPublicWaitlist,
  unsubscribeEmail,
} from "@/lib/api";
import { renderInLanguage } from "@/test/renderInLanguage";
import { ClaimOffer } from "./ClaimOffer";
import { PublicWaitlistForm } from "./PublicWaitlistForm";
import { Unsubscribe } from "./Unsubscribe";

vi.mock("@/lib/api", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/api")>()),
  claimOffer: vi.fn(),
  getPublicClinic: vi.fn(),
  getPublicOffer: vi.fn(),
  getUnsubscribe: vi.fn(),
  joinPublicWaitlist: vi.fn(),
  unsubscribeEmail: vi.fn(),
}));

const NAME = "Salon Fictif";
const LANGS = ["fr", "en"] as const;

beforeEach(() => {
  vi.resetAllMocks();
});

const UI = {
  fr: {
    join: "M'inscrire à la liste d'attente",
    email: "Courriel",
    name: "Nom complet",
    label: "Établissement",
    claim: "Prendre cette place",
    unsubscribe: "Confirmer la désinscription",
    joined: "Vous êtes sur la liste d'attente",
  },
  en: {
    join: "Join the waitlist",
    email: "Email",
    name: "Full name",
    label: "Business",
    claim: "Claim this slot",
    unsubscribe: "Confirm unsubscription",
    joined: "You are on the waitlist",
  },
} as const;

function waitlist(
  lang: Lang,
  clinicName: string,
  mode: "consent" | "joined" | "closed" = "consent",
) {
  vi.mocked(getPublicClinic).mockResolvedValue({
    clinicName,
    clinicSlug: "salon-fictif",
    services:
      mode === "closed"
        ? []
        : [{ id: 1, name: "Coupe", durationMinutes: 30 }],
  });
  vi.mocked(joinPublicWaitlist).mockResolvedValue({
    id: 1,
    clinicName,
    serviceName: "Coupe",
    notifyChannel: "EMAIL",
    status: "WAITING",
  });
  renderInLanguage(lang, <PublicWaitlistForm clinicSlug="salon-fictif" />);
}

async function submitWaitlist(lang: Lang, consent: boolean) {
  const u = UI[lang];
  const submit = await screen.findByRole("button", { name: u.join });
  fireEvent.change(screen.getByLabelText(u.name), {
    target: { value: "Marie Roy" },
  });
  fireEvent.click(screen.getByRole("radio", { name: u.email }));
  fireEvent.change(screen.getByRole("textbox", { name: u.email }), {
    target: { value: "marie@example.com" },
  });
  if (consent) fireEvent.click(screen.getByRole("checkbox"));
  fireEvent.click(submit);
}

const RECORDED = {
  code: "UNSUBSCRIBE_RECORDED_PENDING",
  message: "Not displayed.",
} as const;

async function show(
  scenario: Scenario,
  lang: Lang,
  clinicName: string,
): Promise<void> {
  const u = UI[lang];
  switch (scenario) {
    case "consent":
      waitlist(lang, clinicName);
      await submitWaitlist(lang, false);
      return;
    case "already":
      waitlist(lang, clinicName, "joined");
      vi.mocked(joinPublicWaitlist).mockRejectedValue(
        new ApiError(409, "WAITLIST_ALREADY_JOINED", "Already joined"),
      );
      await submitWaitlist(lang, true);
      return;
    case "notFound":
      waitlist(lang, clinicName, "joined");
      vi.mocked(joinPublicWaitlist).mockRejectedValue(
        new ApiError(404, null, "Not found"),
      );
      await submitWaitlist(lang, true);
      return;
    case "closed":
      waitlist(lang, clinicName, "closed");
      return;
    case "claim":
      vi.mocked(getPublicOffer).mockResolvedValue({
        token: "token",
        status: "PENDING",
        expiresAt: new Date(Date.now() + 3_600_000).toISOString(),
        clinicName,
        serviceName: "Coupe",
        practitionerName: "Alex Test",
        startsAt: new Date(Date.now() + 7_200_000).toISOString(),
        endsAt: new Date(Date.now() + 9_000_000).toISOString(),
      });
      vi.mocked(claimOffer).mockRejectedValue(
        new ApiError(409, "WAITLIST_ENTRY_INELIGIBLE", "refused"),
      );
      renderInLanguage(lang, <ClaimOffer token="token" />);
      fireEvent.click(await screen.findByRole("button", { name: u.claim }));
      return;
    case "unsubscribe":
      vi.mocked(getUnsubscribe).mockResolvedValue({
        clinicName,
        emailUnsubscribed: false,
      });
      vi.mocked(unsubscribeEmail).mockResolvedValue(RECORDED);
      renderInLanguage(lang, <Unsubscribe token="token" />);
      fireEvent.click(
        await screen.findByRole("button", { name: u.unsubscribe }),
      );
      return;
  }
}

type Scenario =
  | "consent"
  | "already"
  | "notFound"
  | "closed"
  | "claim"
  | "unsubscribe";

const CASES: {
  scenario: Scenario;
  fr: [named: string, fallback: string];
  en: [named: string, fallback: string];
}[] = [
  {
    scenario: "consent",
    fr: [
      "Cochez cette case pour que Salon Fictif puisse vous prévenir.",
      "Cochez cette case pour que l'établissement puisse vous prévenir.",
    ],
    en: [
      "Check this box so Salon Fictif can notify you.",
      "Check this box so the business can notify you.",
    ],
  },
  {
    scenario: "already",
    fr: [
      "Tout est en ordre : votre inscription est bien enregistrée. Salon Fictif vous préviendra si un créneau se libère.",
      "Tout est en ordre : votre inscription est bien enregistrée. L'établissement vous préviendra si un créneau se libère.",
    ],
    en: [
      "Everything is in order: your registration is on file. Salon Fictif will notify you if a slot opens up.",
      "Everything is in order: your registration is on file. You will be notified if a slot opens up.",
    ],
  },
  {
    scenario: "closed",
    fr: [
      "Salon Fictif n'offre aucun service en ligne pour l'instant. Revenez plus tard ou contactez Salon Fictif.",
      "L'établissement n'offre aucun service en ligne pour l'instant. Revenez plus tard ou contactez l'établissement.",
    ],
    en: [
      "Salon Fictif has no services available online right now. Check back later or contact Salon Fictif.",
      "The business has no services available online right now. Check back later or contact the business.",
    ],
  },
  {
    scenario: "notFound",
    fr: [
      "Impossible de trouver Salon Fictif ou ce service. Rechargez la page pour voir les services offerts.",
      "Cet établissement ou ce service est introuvable. Rechargez la page pour voir les services offerts.",
    ],
    en: [
      "Could not find Salon Fictif or this service. Reload the page to see the services it offers.",
      "This business or service could not be found. Reload the page to see the services it offers.",
    ],
  },
  {
    scenario: "claim",
    fr: [
      "Contactez Salon Fictif si vous avez des questions.",
      "Contactez l'établissement si vous avez des questions.",
    ],
    en: [
      "Contact Salon Fictif if you have any questions.",
      "Contact the business if you have any questions.",
    ],
  },
  {
    scenario: "unsubscribe",
    fr: [
      "Votre demande est enregistrée. Vous ne recevrez plus de courriels de Salon Fictif.",
      "Votre demande est enregistrée. Vous ne recevrez plus de courriels de cet établissement.",
    ],
    en: [
      "Your request has been recorded. You will no longer receive emails from Salon Fictif.",
      "Your request has been recorded. You will no longer receive emails from this business.",
    ],
  },
];

describe.each(LANGS)("patient messages (%s)", (lang) => {
  describe.each(CASES)("$scenario", (c) => {
    it.each([
        ["with a name", NAME, 0],
        ["without a name", "", 1],
      ] as const)("shows the right message %s", async (_kind, clinicName, index) => {
      await show(c.scenario, lang, clinicName);
      const element = await screen.findByText(c[lang][index], { exact: true });
      expect(element).toBeVisible();
      expect(element.textContent).toBe(c[lang][index]);
    });

    it("renders a business name containing HTML as text", async () => {
      const unsafe = '<script>alert("x")</script>';
      await show(c.scenario, lang, unsafe);
      const expected = c[lang][0].replaceAll(NAME, () => unsafe);
      const element = await screen.findByText(expected, { exact: true });
      expect(element).toBeVisible();
      expect(element.textContent).toBe(expected);
      expect(document.body.querySelector("script")).toBeNull();
      expect(element.children).toHaveLength(0);
    });
  });

  it("keeps the unsubscribe fallback when the first response has no name", async () => {
    vi.mocked(getUnsubscribe).mockResolvedValue(RECORDED);
    renderInLanguage(lang, <Unsubscribe token="token" />);
    const expected = CASES.find((c) => c.scenario === "unsubscribe")![lang][1];
    expect(
      (await screen.findByRole("heading", { level: 1, name: expected }))
        .textContent,
    ).toBe(expected);
  });

  it("labels the public business field with the business wording", async () => {
    expect(dictionaries[lang].publicWaitlist.clinic).toBe(UI[lang].label);
    waitlist(lang, NAME, "joined");
    await submitWaitlist(lang, true);
    await screen.findByText(UI[lang].joined, { exact: true });
    const label = screen.getByText(UI[lang].label, { exact: true });
    expect(label.textContent).toBe(UI[lang].label);
    expect(label).toBeVisible();
    expect(screen.queryByText(lang === "fr" ? "Clinique" : "Clinic", {
      exact: true,
    })).toBeNull();
  });
});

function strings(value: unknown, path: string): [string, string][] {
  if (typeof value === "string") return [[path, value]];
  if (value && typeof value === "object") {
    return Object.entries(value).flatMap(([key, child]) =>
      strings(child, path + "." + key),
    );
  }
  return [];
}

it("uses the correct French elision before établissement in every text", () => {
  const all = [
    ...strings(dictionaries.fr, "fr"),
    ...strings(adminDeliveryTexts.fr, "adminDeliveryStats.fr"),
  ];
  expect(all.length).toBeGreaterThan(100);
  expect(
    all.filter(([, text]) => /\b(le|la|de|que)\s+établissement(s)?\b/iu.test(text)),
  ).toEqual([]);
  expect(dictionaries.fr.claim.ineligibleContact).toBe(
    "Contactez l'établissement si vous avez des questions.",
  );
  const joined = all.map(([, text]) => text.replace(/’/g, "'")).join("\n");
  expect(joined).toContain("l'établissement");
  expect(joined).toContain("Un nom d'établissement");
});

it("uses the fallback when the recorded unsubscribe page only knows whitespace", async () => {
  await show("unsubscribe", "fr", "   ");
  const expected =
    "Votre demande est enregistrée. Vous ne recevrez plus de courriels de cet établissement.";
  expect((await screen.findByRole("heading", { level: 1, name: expected })).textContent).toBe(expected);
});
