import { act, fireEvent, screen, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { Lang } from "@/i18n/dictionaries";
import { ApiError, claimOffer, getPublicOffer } from "@/lib/api";
import { renderInLanguage } from "@/test/renderInLanguage";
import { BUSY_TEXTS, SERVICE_BUSY_BODY } from "@/test/serviceBusy";
import type { PublicOfferResponse } from "@/types/api";
import { ClaimOffer } from "./ClaimOffer";

vi.mock("@/lib/api", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/api")>()),
  getPublicOffer: vi.fn(),
  claimOffer: vi.fn(),
}));

const TOKEN = "jeton/1";
const NOW = Date.parse("2026-12-28T18:00:00Z");

const OFFER: PublicOfferResponse = {
  token: TOKEN,
  status: "PENDING",
  expiresAt: new Date(NOW + 1450_000).toISOString(),
  clinicName: "Clinique Test",
  serviceName: "Nettoyage & examen",
  practitionerName: "Dre Lavoie",
  startsAt: "2026-12-29T13:30:00Z",
  endsAt: "2026-12-29T14:30:00Z",
};

const TEXTS = {
  fr: {
    title: "Une place s’est libérée pour vous",
    day: "mardi 29 décembre",
    start: "8 h 30",
    until: "Jusqu’à 9 h 30 HNE",
    practitioner: "Avec Dre Lavoie",
    timer: "Temps restant pour répondre",
    submit: "Prendre cette place",
    ignore:
      "Pas disponible ? Ignorez cette offre : vous gardez votre rang sur la liste d’attente.",
    confirmed: "C’est confirmé",
    ics: "Ajouter à mon calendrier (.ics)",
    google: /^Ouvrir dans Google Agenda ?\(nouvel onglet\)$/,
    taken: "Quelqu’un a répondu avant vous",
    expired: "Cette offre a expiré",
    waiting: "Votre place sur la liste d’attente",
    rank:
      "Si votre inscription est toujours active, vous gardez votre rang sur la liste d’attente et nous vous écrirons dès qu’une autre place se libère.",
    unconditional: /toujours sur la liste|Vous gardez votre rang pour/,
    close: "Vous n’avez rien à faire. Vous pouvez fermer cette page.",
    ineligible: "Cette offre n’est plus disponible pour vous",
  },
  en: {
    title: "A slot has opened up for you",
    day: "Tuesday, December 29",
    start: "8:30 a.m.",
    until: "Until 9:30 a.m. EST",
    practitioner: "With Dre Lavoie",
    timer: "Time left to respond",
    submit: "Claim this slot",
    ignore:
      "Not available? Ignore this offer — you keep your spot on the waitlist.",
    confirmed: "You’re confirmed",
    ics: "Add to my calendar (.ics)",
    google: /^Open in Google Calendar ?\(new tab\)$/,
    taken: "Someone else answered first",
    expired: "This offer has expired",
    waiting: "Your spot on the waitlist",
    rank:
      "If your waitlist registration is still active, you keep your place on the waitlist and we’ll message you as soon as another slot opens.",
    unconditional: /still on the waitlist|You keep your spot for/i,
    close: "There is nothing you need to do. You can close this page.",
    ineligible: "This offer is no longer available to you",
  },
} as const;

const LANGS = ["fr", "en"] as const;

beforeEach(() => {
  vi.useFakeTimers({ now: NOW });
  vi.mocked(getPublicOffer).mockReset();
  vi.mocked(claimOffer).mockReset();
});
afterEach(() => {
  vi.useRealTimers();
});

const settle = (ms = 0) => act(() => vi.advanceTimersByTimeAsync(ms));

async function open(lang: Lang, offer: Partial<PublicOfferResponse> = {}) {
  vi.mocked(getPublicOffer).mockResolvedValue({ ...OFFER, ...offer });
  renderInLanguage(lang, <ClaimOffer token={TOKEN} />);
  await settle();
}

async function claim(lang: Lang) {
  fireEvent.click(screen.getByRole("button", { name: TEXTS[lang].submit }));
  await settle();
}

const heading = () => screen.getByRole("heading", { level: 1 });

describe.each(LANGS)("claim page (%s)", (lang) => {
  const text = TEXTS[lang];

  it("sums up a pending offer above a sticky action bar", async () => {
    await open(lang);
    expect(heading()).toHaveTextContent(text.title);
    for (const fact of [text.day, text.start, text.until, text.practitioner]) {
      expect(screen.getByText(fact)).toBeVisible();
    }
    expect(screen.getByText("Nettoyage & examen")).toBeVisible();
    // Length only: the API gave no price.
    expect(screen.getByText(/^1\sh$/)).toBeVisible();

    const timer = screen.getByRole("timer", { name: text.timer });
    expect(timer).toHaveAttribute("aria-live", "off");
    expect(timer).toHaveTextContent("24 min 10 s");
    await settle(1000);
    expect(timer).toHaveTextContent("24 min 09 s");

    const button = screen.getByRole("button", { name: text.submit });
    const ignore = screen.getByText(text.ignore);
    const bar = button.closest(".sticky");
    expect(bar).toContainElement(timer);
    expect(bar).toContainElement(ignore);
    const { DOCUMENT_POSITION_FOLLOWING: FOLLOWING } = Node;
    expect(timer.compareDocumentPosition(button) & FOLLOWING).toBeTruthy();
    expect(button.compareDocumentPosition(ignore) & FOLLOWING).toBeTruthy();
  });

  it("confirms a claimed offer with its calendar links", async () => {
    await open(lang, { status: "CLAIMED" });
    expect(heading()).toHaveTextContent(text.confirmed);
    expect(heading()).toHaveFocus();
    expect(screen.getByText(text.start)).toBeVisible();

    const ics = screen.getByRole("link", { name: text.ics });
    expect(ics.getAttribute("href")).toMatch(
      /\/public\/offers\/jeton%2F1\/calendar\.ics$/,
    );
    expect(ics).toHaveAttribute("download");
    const google = screen.getByRole("link", { name: text.google });
    expect(google.getAttribute("href")).toMatch(
      /^https:\/\/calendar\.google\.com\/.*20261229T133000Z%2F20261229T143000Z/,
    );
    expect(google).toHaveAttribute("target", "_blank");
    expect(google).toHaveAttribute("rel", "noopener noreferrer");
    expect(screen.queryByRole("timer")).toBeNull();
  });

  it.each([
    ["SUPERSEDED", text.taken],
    ["EXPIRED", text.expired],
  ] as const)("reassures conditionally about the waitlist rank (%s)", async (status, title) => {
    await open(lang, { status });
    expect(heading()).toHaveTextContent(title);
    expect(heading()).toHaveFocus();
    expect(
      screen.getByRole("heading", { level: 2, name: text.waiting }),
    ).toBeVisible();
    expect(screen.getByText(text.rank)).toBeVisible();
    expect(screen.getByText(text.close)).toBeVisible();
    // Never states unconditionally that the patient is still on the waitlist.
    expect(document.body).not.toHaveTextContent(text.unconditional);
    expect(screen.queryByRole("button", { name: text.submit })).toBeNull();
  });

  it("does not promise a rank to an ineligible patient", async () => {
    await open(lang);
    vi.mocked(claimOffer).mockRejectedValue(
      new ApiError(409, "WAITLIST_ENTRY_INELIGIBLE", "refused"),
    );
    await claim(lang);
    expect(heading()).toHaveTextContent(text.ineligible);
    expect(heading()).toHaveFocus();
    expect(screen.queryByText(text.waiting)).toBeNull();
    expect(screen.queryByText(text.rank)).toBeNull();
    // A definite refusal: the offer is not read again.
    expect(getPublicOffer).toHaveBeenCalledTimes(1);
  });

  it("switches to the expired screen when the time runs out", async () => {
    await open(lang, { expiresAt: new Date(NOW + 2000).toISOString() });
    await settle(1000);
    expect(screen.getByRole("timer")).toHaveTextContent(/^1\ss$/);
    await settle(1000);
    expect(screen.queryByRole("timer")).toBeNull();
    expect(heading()).toHaveTextContent(text.expired);
    expect(heading()).toHaveFocus();
    expect(screen.getByText(text.waiting)).toBeVisible();
  });
});

it("shows a pending offer already past its deadline as expired", async () => {
  await open("fr", { expiresAt: new Date(NOW - 1000).toISOString() });
  expect(heading()).toHaveTextContent(TEXTS.fr.expired);
});

it("lets a claim in flight decide its outcome past the deadline", async () => {
  await open("fr", { expiresAt: new Date(NOW + 2000).toISOString() });
  let resolve!: (value: Awaited<ReturnType<typeof claimOffer>>) => void;
  vi.mocked(claimOffer).mockReturnValue(
    new Promise((done) => {
      resolve = done;
    }),
  );
  await claim("fr");
  await settle(5000);
  expect(heading()).toHaveTextContent(TEXTS.fr.title);
  expect(
    screen.getByRole("button", { name: "Réservation en cours…" }),
  ).toBeDisabled();
  resolve({
    status: "CLAIMED",
    slotId: 1,
    startsAt: OFFER.startsAt,
    clinicName: OFFER.clinicName,
    clinicAddress: "1 rue Test",
  });
  await settle();
  expect(heading()).toHaveTextContent(TEXTS.fr.confirmed);
  expect(screen.getByText("1 rue Test")).toBeVisible();
});

it("sends a single claim for two clicks in a row", async () => {
  await open("fr");
  vi.mocked(claimOffer).mockReturnValue(new Promise(() => {}));
  const button = screen.getByRole("button", { name: TEXTS.fr.submit });
  act(() => {
    button.click();
    button.click();
  });
  expect(claimOffer).toHaveBeenCalledTimes(1);
});

it("keeps the rate limit notice in the action bar", async () => {
  await open("fr");
  vi.mocked(claimOffer).mockRejectedValue(
    new ApiError(429, "TOO_MANY_REQUESTS", "slow down"),
  );
  await claim("fr");
  const alert = screen.getByRole("alert");
  expect(alert).toHaveTextContent("Trop de tentatives.");
  const button = screen.getByRole("button", { name: TEXTS.fr.submit });
  expect(button).toBeEnabled();
  expect(button.closest(".sticky")).toContainElement(alert);
});

it.each([
  ["PENDING", TEXTS.fr.title],
  ["CLAIMED", TEXTS.fr.confirmed],
  ["SUPERSEDED", TEXTS.fr.taken],
] as const)(
  "reads the offer again after an ambiguous claim (%s)",
  async (status, title) => {
    await open("fr");
    vi.mocked(claimOffer).mockRejectedValue(new ApiError(0, null, "network"));
    vi.mocked(getPublicOffer).mockResolvedValue({ ...OFFER, status });
    await claim("fr");
    expect(getPublicOffer).toHaveBeenCalledTimes(2);
    expect(heading()).toHaveTextContent(title);
    if (status === "PENDING") {
      expect(screen.getByRole("alert")).toHaveTextContent(
        "Votre tentative précédente n’a pas pu être confirmée.",
      );
    }
  },
);

it("checks the outcome before claiming again after an unknown one", async () => {
  await open("fr");
  vi.mocked(claimOffer).mockRejectedValue(new ApiError(0, null, "network"));
  vi.mocked(getPublicOffer).mockRejectedValue(new ApiError(0, null, "network"));
  await claim("fr");
  expect(heading()).toHaveTextContent("Une erreur est survenue");
  expect(screen.getByText(/Offre valable jusqu’au/)).toBeVisible();

  vi.mocked(getPublicOffer).mockResolvedValue({ ...OFFER, status: "CLAIMED" });
  fireEvent.click(screen.getByRole("button", { name: "Réessayer" }));
  await settle();
  expect(heading()).toHaveTextContent(TEXTS.fr.confirmed);
  expect(claimOffer).toHaveBeenCalledTimes(1);
});

describe.each(LANGS)("claim answered 503 SERVICE_BUSY (%s)", (lang) => {
  const text = TEXTS[lang];
  const BUSY = new ApiError(503, "SERVICE_BUSY", SERVICE_BUSY_BODY.message, {
    retryAfterSeconds: 2,
  });
  const retry = lang === "fr" ? "Réessayer" : "Try again";

  beforeEach(async () => {
    await open(lang);
    vi.mocked(claimOffer).mockRejectedValue(BUSY);
  });

  it.each([
    ["CLAIMED", text.confirmed],
    ["SUPERSEDED", text.taken],
    ["EXPIRED", text.expired],
  ] as const)("shows the outcome read again (%s)", async (status, title) => {
    vi.mocked(getPublicOffer).mockResolvedValue({ ...OFFER, status });
    await claim(lang);
    expect(getPublicOffer).toHaveBeenCalledTimes(2);
    expect(heading()).toHaveTextContent(title);
    expect(screen.queryByText(BUSY_TEXTS[lang])).toBeNull();
    expect(claimOffer).toHaveBeenCalledTimes(1);
  });

  it("offers a pending offer again, and only claims on a click", async () => {
    const reading = Promise.withResolvers<PublicOfferResponse>();
    vi.mocked(getPublicOffer).mockReturnValue(reading.promise);
    await claim(lang);
    // Nothing can be claimed until the offer is read again.
    expect(getPublicOffer).toHaveBeenCalledTimes(2);
    expect(screen.queryByText(BUSY_TEXTS[lang])).toBeNull();
    expect(screen.queryByRole("button", { name: text.submit })).toBeNull();

    reading.resolve(OFFER);
    await settle();
    expect(screen.getByRole("alert")).toHaveTextContent(BUSY_TEXTS[lang]);
    expect(screen.getByRole("button", { name: text.submit })).toBeEnabled();

    // Well past the Retry-After.
    await settle(60_000);
    expect(claimOffer).toHaveBeenCalledTimes(1);

    vi.mocked(claimOffer).mockResolvedValue({
      status: "CLAIMED",
      slotId: 1,
      startsAt: OFFER.startsAt,
      clinicName: OFFER.clinicName,
    });
    await claim(lang);
    expect(heading()).toHaveTextContent(text.confirmed);
    expect(claimOffer).toHaveBeenCalledTimes(2);
  });

  it.each([
    ["busy", BUSY],
    ["offline", new ApiError(0, null, "network")],
  ])(
    "reads the offer before any new claim when it cannot be read again (%s)",
    async (_, failure) => {
      vi.mocked(getPublicOffer).mockRejectedValue(failure);
      await claim(lang);
      expect(screen.getByText(BUSY_TEXTS[lang])).toBeVisible();
      expect(screen.queryByRole("button", { name: text.submit })).toBeNull();
      await settle(60_000);
      expect(getPublicOffer).toHaveBeenCalledTimes(2);

      vi.mocked(getPublicOffer).mockResolvedValue({
        ...OFFER,
        status: "CLAIMED",
      });
      fireEvent.click(screen.getByRole("button", { name: retry }));
      await settle();
      expect(heading()).toHaveTextContent(text.confirmed);
      expect(claimOffer).toHaveBeenCalledTimes(1);
    },
  );
});

it("does not take another 503 for an overload", async () => {
  await open("fr");
  vi.mocked(claimOffer).mockRejectedValue(new ApiError(503, null, "Down"));
  await claim("fr");
  expect(screen.getByRole("alert")).toHaveTextContent(
    "Votre tentative précédente n’a pas pu être confirmée.",
  );
});

describe("clinic contact details", () => {
  it.each([
    ["514-555-0199", "tel:5145550199"],
    ["+1 (514) 555-0199", "tel:+15145550199"],
    ["514 555-0199, poste 12", "tel:5145550199"],
  ])("shows the address and links the phone %s", async (clinicPhone, href) => {
    await open("fr", {
      status: "CLAIMED",
      clinicAddress: " 1234, boul. Saint-Laurent, Montréal ",
      clinicPhone,
    });
    expect(
      screen.getByText("1234, boul. Saint-Laurent, Montréal"),
    ).toBeVisible();
    expect(screen.getByRole("link", { name: clinicPhone })).toHaveAttribute(
      "href",
      href,
    );
  });

  it.each([
    ["absent", {}],
    ["null", { clinicAddress: null, clinicPhone: null }],
    ["empty", { clinicAddress: "", clinicPhone: "" }],
    ["blank", { clinicAddress: "  ", clinicPhone: " \n" }],
  ])("shows nothing in their place when %s", async (_, contact) => {
    await open("fr", { status: "CLAIMED", ...contact });
    // The header is not a patient one here, so this is the only mention.
    const name = screen.getByText("Clinique Test");
    expect(name.parentElement!.childElementCount).toBe(1);
    expect(document.querySelector('a[href^="tel:"]')).toBeNull();
    expect(document.body).not.toHaveTextContent(/\[|adresse|téléphone|null/i);
  });
});

it("omits an empty practitioner and shows a price given by the API", async () => {
  await open("fr", { practitionerName: " ", priceCents: 8500 });
  expect(screen.queryByText(/^Avec/)).toBeNull();
  expect(screen.getByText(/^1\sh · 85\s\$$/)).toBeVisible();
});

it("follows the language toggle", async () => {
  await open("fr");
  const banner = within(screen.getByRole("banner"));
  fireEvent.click(banner.getByRole("button", { name: "EN, English" }));
  expect(heading()).toHaveTextContent(TEXTS.en.title);
  expect(screen.getByRole("button", { name: TEXTS.en.submit })).toBeEnabled();
  expect(screen.getByText(TEXTS.en.ignore)).toBeVisible();
  expect(screen.queryByText(TEXTS.fr.ignore)).toBeNull();
  fireEvent.click(banner.getByRole("button", { name: "FR, français" }));
  expect(heading()).toHaveTextContent(TEXTS.fr.title);
  expect(getPublicOffer).toHaveBeenCalledTimes(1);
});
