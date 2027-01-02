import { cleanup, screen, within } from "@testing-library/react";
import { renderToStaticMarkup } from "react-dom/server";
import { beforeEach, describe, expect, it, vi } from "vitest";
import PatientLayout from "@/app/(patient)/layout";
import SiteLayout from "@/app/(site)/layout";
import RootLayout from "@/app/layout";
import NotFound from "@/app/not-found";
import { getPublicClinic, getPublicOffer } from "@/lib/api";
import { useSession, type SessionState } from "@/lib/session";
import { renderInLanguage } from "@/test/renderInLanguage";
import { ClaimOffer } from "./ClaimOffer";
import { PublicWaitlistForm } from "./PublicWaitlistForm";

vi.mock("@/lib/session", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/session")>()),
  useSession: vi.fn(),
}));
vi.mock("@/lib/api", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/api")>()),
  getPublicClinic: vi.fn(),
  getPublicOffer: vi.fn(),
}));

const ANONYMOUS: SessionState = { status: "anonymous" };
const SIGNED_IN = { status: "authenticated" } as SessionState;

const PORTAL = {
  fr: { login: "Espace professionnel", dashboard: "Tableau de bord" },
  en: { login: "Business sign-in", dashboard: "Dashboard" },
} as const;

beforeEach(() => {
  vi.mocked(useSession).mockReturnValue(ANONYMOUS);
});

function expectToggle(header: HTMLElement) {
  expect(
    within(header)
      .getAllByRole("button")
      .map((button) => button.textContent),
  ).toEqual(["FR", "EN"]);
}

describe.each(["fr", "en"] as const)("header (%s)", (lang) => {
  it("has the brand and the language toggle only on patient pages", () => {
    for (const session of [ANONYMOUS, SIGNED_IN]) {
      vi.mocked(useSession).mockReturnValue(session);
      renderInLanguage(lang, null, PatientLayout);
      const header = screen.getByRole("banner");
      expect(within(header).queryByRole("link")).toBeNull();
      expect(header).not.toHaveTextContent(PORTAL[lang].login);
      expect(header).not.toHaveTextContent(PORTAL[lang].dashboard);
      expect(header).toHaveTextContent("CréneauLibre");
      expect(header).toHaveClass("print:hidden");
      expectToggle(header);
      cleanup();
    }
  });

  it("has the clinic links on the other pages", () => {
    renderInLanguage(lang, null);
    const header = screen.getByRole("banner");
    expect(
      within(header).getByRole("link", { name: PORTAL[lang].login }),
    ).toHaveAttribute("href", "/login");
    expectToggle(header);
  });

  it("links to the dashboard once signed in", () => {
    vi.mocked(useSession).mockReturnValue(SIGNED_IN);
    renderInLanguage(lang, null);
    expect(
      screen.getByRole("link", { name: PORTAL[lang].dashboard }),
    ).toHaveAttribute("href", "/dashboard");
  });
});

it.each(["PENDING", "CLAIMED", "SUPERSEDED", "EXPIRED"] as const)(
  "shows the clinic of the offer once loaded (%s)",
  async (status) => {
    vi.mocked(getPublicOffer).mockResolvedValue({
      token: "abc",
      status,
      expiresAt: new Date(Date.now() + 600_000).toISOString(),
      clinicName: "Clinique Test",
      serviceName: "Nettoyage",
      practitionerName: "",
      startsAt: "2026-12-29T13:30:00Z",
      endsAt: "2026-12-29T14:30:00Z",
    });
    renderInLanguage("fr", <ClaimOffer token="abc" />, PatientLayout);
    const header = screen.getByRole("banner");
    expect(header).toHaveTextContent("CréneauLibre");
    expect(await within(header).findByText("Clinique Test")).toBeVisible();
    expect(header).not.toHaveTextContent("CréneauLibre");
  },
);

it("shows the clinic of the waitlist once loaded", async () => {
  vi.mocked(getPublicClinic).mockResolvedValue({
    clinicName: "Clinique Test",
    clinicSlug: "clinique-test",
    services: [{ id: 1, name: "Nettoyage", durationMinutes: 30 }],
  });
  renderInLanguage(
    "fr",
    <PublicWaitlistForm clinicSlug="clinique-test" />,
    PatientLayout,
  );
  const header = screen.getByRole("banner");
  expect(await within(header).findByText("Clinique Test")).toBeVisible();
});

it.each([
  { name: "site", Layout: SiteLayout, portal: true },
  { name: "patient", Layout: PatientLayout, portal: false },
])("renders one header on the server ($name)", ({ Layout, portal }) => {
  const html = renderToStaticMarkup(
    <RootLayout params={Promise.resolve({})}>
      <Layout>Contenu</Layout>
    </RootLayout>,
  );
  expect(html.match(/<header/g)).toHaveLength(1);
  expect(html.includes(PORTAL.fr.login)).toBe(portal);
  expect(html).toMatch(/Contenu<\/main><footer/);
});

it("keeps the site header on unknown URLs", () => {
  const html = renderToStaticMarkup(
    <RootLayout params={Promise.resolve({})}>
      <NotFound />
    </RootLayout>,
  );
  expect(html.match(/<header/g)).toHaveLength(1);
  expect(html).toContain(PORTAL.fr.login);
});
