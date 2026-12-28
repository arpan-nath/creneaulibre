import { screen, within } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import NotFound from "@/app/not-found";
import { dictionaries } from "@/i18n/dictionaries";
import { useSession, type SessionState } from "@/lib/session";
import { visit } from "@/test/navigation";
import { renderInLanguage } from "@/test/renderInLanguage";
import { HomeContent } from "./HomeContent";

vi.mock("next/navigation", () => import("@/test/navigation"));
vi.mock("next/link", () => import("@/test/navigation"));
vi.mock("@/lib/session", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/session")>()),
  useSession: vi.fn(),
}));

const REGISTER = "/login?mode=register";

beforeEach(() => {
  vi.mocked(useSession).mockReturnValue({ status: "anonymous" });
  visit("/");
});

describe.each(["fr", "en"] as const)("home page (%s)", (lang) => {
  const { home, header } = dictionaries[lang];

  it("offers the trial from the header to the last section", () => {
    renderInLanguage(lang, <HomeContent />);
    expect(
      within(screen.getByRole("banner")).getByRole("link", {
        name: header.trial,
      }),
    ).toHaveAttribute("href", REGISTER);
    expect(
      within(
        screen.getByRole("region", { name: home.closingTitle }),
      ).getByRole("link", { name: home.planCta }),
    ).toHaveAttribute("href", REGISTER);
  });

  it("answers the questions of a clinic", () => {
    renderInLanguage(lang, <HomeContent />);
    const faq = within(screen.getByRole("region", { name: home.faqTitle }));
    expect(faq.getAllByRole("group")).toHaveLength(home.faq.length);
    expect(faq.getByRole("link", { name: home.faqPrivacy })).toHaveAttribute(
      "href",
      "/privacy",
    );
  });

  it("does not offer a trial to someone signed in", () => {
    vi.mocked(useSession).mockReturnValue({
      status: "authenticated",
    } as SessionState);
    renderInLanguage(lang, <HomeContent />);
    expect(screen.queryByRole("link", { name: header.trial })).toBeNull();
    expect(
      screen.getAllByRole("link", { name: home.openDashboard }),
    ).toHaveLength(2);
  });
});

it("does not repeat the trial link on the sign-in page", () => {
  visit("/login");
  renderInLanguage("fr", null);
  expect(screen.queryByRole("link", { name: "Essai gratuit" })).toBeNull();
});

it.each([
  ["fr", "Cette page est introuvable", "Aller à l'accueil"],
  ["en", "This page could not be found", "Go to the home page"],
] as const)("gives a way out of an unknown page (%s)", (lang, title, link) => {
  renderInLanguage(lang, <NotFound />, ({ children }) => children);
  expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent(title);
  expect(screen.getByRole("link", { name: link })).toHaveAttribute("href", "/");
});
