import { act, screen, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { metadata as claim } from "@/app/(patient)/claim/[token]/page";
import { metadata as unsubscribe } from "@/app/(patient)/unsubscribe/[token]/page";
import { metadata as waitlist } from "@/app/(patient)/waitlist/[clinicSlug]/page";
import { metadata as audit } from "@/app/(site)/dashboard/audit/page";
import { metadata as billing } from "@/app/(site)/dashboard/billing/page";
import { metadata as calendar } from "@/app/(site)/dashboard/calendar/page";
import { metadata as team } from "@/app/(site)/dashboard/team/page";
import { metadata as invite } from "@/app/(site)/invite/[token]/page";
import { metadata as login } from "@/app/(site)/login/page";
import { metadata as privacy } from "@/app/(site)/privacy/page";
import { metadata as terms } from "@/app/(site)/terms/page";
import { metadata as root } from "@/app/layout";
import { metadata as notFound } from "@/app/not-found";
import { dictionaries } from "@/i18n/dictionaries";
import { useSession } from "@/lib/session";
import { useRouter, visit } from "@/test/navigation";
import { renderInLanguage } from "@/test/renderInLanguage";
import { pageTitle, RouteEffects } from "./RouteEffects";
import { SkipLink } from "./SkipLink";

vi.mock("next/navigation", () => import("@/test/navigation"));
vi.mock("next/link", () => import("@/test/navigation"));
vi.mock("@/lib/session", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/session")>()),
  useSession: vi.fn(),
}));

beforeEach(() => {
  vi.mocked(useSession).mockReturnValue({ status: "anonymous" });
  visit("/");
});

const go = (url: string) =>
  // The router of the tests has no real hook inside.
  act(() => useRouter().push(url));

describe("titles", () => {
  it.each([
    ["/login", login],
    ["/privacy", privacy],
    ["/terms", terms],
    ["/claim/abc", claim],
    ["/waitlist/abc", waitlist],
    ["/unsubscribe/abc", unsubscribe],
    ["/invite/abc", invite],
    ["/dashboard/team", team],
    ["/dashboard/calendar", calendar],
    ["/dashboard/billing", billing],
    ["/dashboard/audit", audit],
    ["/unknown", notFound],
  ])("are the ones of the metadata in French (%s)", (path, metadata) => {
    expect(pageTitle(path, null, dictionaries.fr)).toBe(
      `${metadata.title} | CréneauLibre`,
    );
  });

  it("keep the default title on the stats page until the API confirms an admin", () => {
    const { fr, en } = dictionaries;
    expect(pageTitle("/admin/stats", null, fr)).toBe(pageTitle("/", null, fr));
    expect(pageTitle("/admin/stats", null, en)).toBe(pageTitle("/", null, en));
    expect(pageTitle("/admin/stats", null, fr, true)).toBe(
      "Statistiques | CréneauLibre",
    );
    expect(pageTitle("/admin/stats", null, en, true)).toBe(
      "Statistics | CréneauLibre",
    );
  });

  it("are the ones of the metadata on the home page", () => {
    expect(root.title).toMatchObject({
      default: pageTitle("/", null, dictionaries.fr),
    });
  });

  it("name each view of the dashboard", () => {
    const { en } = dictionaries;
    expect(pageTitle("/dashboard", null, en)).toBe("Schedule | CréneauLibre");
    expect(pageTitle("/dashboard", "waitlist", en)).toBe(
      "Waitlist | CréneauLibre",
    );
  });

  it("follow the language, even when Next writes the title afterwards", async () => {
    renderInLanguage("en", <RouteEffects />);
    go("/login");
    expect(document.title).toBe("Business sign-in | CréneauLibre");
    document.title = "Espace professionnel | CréneauLibre";
    await waitFor(() =>
      expect(document.title).toBe("Business sign-in | CréneauLibre"),
    );
  });
});

describe("focus", () => {
  it("stays put on the first page, then goes to each new one", () => {
    renderInLanguage("fr", <RouteEffects />);
    const main = screen.getByRole("main");
    expect(main).not.toHaveFocus();
    screen.getByRole("link", { name: "Espace professionnel" }).focus();
    go("/login");
    expect(main).toHaveFocus();
  });

  it("stays on a link of the page that is still there", () => {
    renderInLanguage(
      "fr",
      <>
        <RouteEffects />
        <a href="#x">Équipe</a>
      </>,
    );
    const link = screen.getByRole("link", { name: "Équipe" });
    // jsdom has no layout.
    link.getClientRects = () => [{}] as unknown as DOMRectList;
    link.focus();
    go("/dashboard/team");
    expect(link).toHaveFocus();
  });
});

it.each([
  ["fr", "Aller au contenu"],
  ["en", "Skip to content"],
] as const)("has a skip link to the main element (%s)", (lang, name) => {
  renderInLanguage(lang, <SkipLink />);
  const target = screen.getByRole("link", { name }).getAttribute("href");
  expect(document.querySelector(target!)).toBe(screen.getByRole("main"));
});
