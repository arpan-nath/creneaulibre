import { cleanup, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import DashboardLayout from "@/app/(site)/dashboard/layout";
import { signOut, useSession, type Session } from "@/lib/session";
import { renderInLanguage } from "@/test/renderInLanguage";
import { currentUrl, goBack, visit } from "@/test/navigation";
import type { UserRole } from "@/types/api";
import { useShareWaitlistCount } from "./WaitlistCount";

vi.mock("next/navigation", () => import("@/test/navigation"));
vi.mock("next/link", () => import("@/test/navigation"));
vi.mock("@/lib/session", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/session")>()),
  useSession: vi.fn(),
  signOut: vi.fn(async () => {}),
}));

const TEXT = {
  fr: {
    sidebar: "Pages de la clinique",
    bar: "Navigation rapide",
    daily: "Au quotidien",
    management: "Gestion",
    dailyItems: ["Horaire", "Liste d'attente", "Services"],
    managementItems: ["Calendrier", "Équipe", "Facturation"],
    audit: "Journal d'audit",
    barItems: ["Horaire", "Attente", "Code QR"],
    more: "Plus",
    logout: "Déconnexion",
  },
  en: {
    sidebar: "Clinic pages",
    bar: "Quick navigation",
    daily: "Daily",
    management: "Management",
    dailyItems: ["Schedule", "Waitlist", "Services"],
    managementItems: ["Calendar", "Team", "Billing"],
    audit: "Audit log",
    barItems: ["Schedule", "Waitlist", "QR Code"],
    more: "More",
    logout: "Sign out",
  },
} as const;

function signInAs(role: UserRole, clinicId = 1) {
  vi.mocked(useSession).mockReturnValue({
    status: "authenticated",
    epoch: 1,
    session: {
      clinicId,
      clinicSlug: "clinique-test",
      clinicName: "Clinique Test",
      email: "test@example.com",
      role,
      subscriptionPlan: "SOLO",
      subscriptionStatus: "ACTIVE",
      trialEndsAt: null,
    } satisfies Session,
  });
}

function renderShell(lang: "fr" | "en" = "fr", url = "/dashboard") {
  visit(url);
  renderInLanguage(lang, <DashboardLayout>Contenu</DashboardLayout>);
}

const nav = (name: string) => screen.getByRole("navigation", { name });
const linkNames = (root: HTMLElement) =>
  within(root)
    .getAllByRole("link")
    .map((link) => link.textContent);
/** Text of the current items, which must be at most one. */
const currentItems = (root: HTMLElement) =>
  [...root.querySelectorAll("[aria-current]")].map((item) => item.textContent);

beforeEach(() => signInAs("OWNER"));

describe.each(["fr", "en"] as const)("dashboard navigation (%s)", (lang) => {
  const text = TEXT[lang];

  it.each(["OWNER", "STAFF"] as const)(
    "groups the pages in the sidebar (%s)",
    (role) => {
      signInAs(role);
      renderShell(lang);
      const sidebar = within(nav(text.sidebar));
      expect(linkNames(sidebar.getByRole("list", { name: text.daily }))).toEqual(
        text.dailyItems,
      );
      expect(
        linkNames(sidebar.getByRole("list", { name: text.management })),
      ).toEqual([
        ...text.managementItems,
        ...(role === "OWNER" ? [text.audit] : []),
      ]);
    },
  );

  it.each(["OWNER", "STAFF"] as const)(
    "has the other pages in the mobile menu (%s)",
    async (role) => {
      signInAs(role);
      renderShell(lang);
      const bar = nav(text.bar);
      expect(linkNames(bar)).toEqual(text.barItems);
      await userEvent.click(
        within(bar).getByRole("button", { name: text.more }),
      );
      expect(
        linkNames(screen.getByRole("dialog", { name: text.more })),
      ).toEqual([
        "Services",
        ...text.managementItems,
        ...(role === "OWNER" ? [text.audit] : []),
      ]);
    },
  );
});

it("links to the right URLs", () => {
  renderShell();
  const hrefs = (root: HTMLElement) =>
    within(root)
      .getAllByRole("link")
      .map((link) => link.getAttribute("href"));
  expect(hrefs(nav(TEXT.fr.sidebar))).toEqual([
    "/dashboard",
    "/dashboard?tab=waitlist",
    "/dashboard?tab=services",
    "/dashboard/calendar",
    "/dashboard/team",
    "/dashboard/billing",
    "/dashboard/audit",
  ]);
  expect(hrefs(nav(TEXT.fr.bar))).toEqual([
    "/dashboard",
    "/dashboard?tab=waitlist",
    "/dashboard?tab=qr",
  ]);
});

it.each([
  ["/dashboard", "Horaire", "Horaire"],
  ["/dashboard?tab=unknown", "Horaire", "Horaire"],
  ["/dashboard?tab=waitlist", "Liste d'attente", "Attente"],
  ["/dashboard?tab=qr", "Liste d'attente", "Code QR"],
  ["/dashboard?tab=services", "Services", "Plus"],
  ["/dashboard/calendar", "Calendrier", "Plus"],
  ["/dashboard/team", "Équipe", "Plus"],
  ["/dashboard/billing?checkout=success", "Facturation", "Plus"],
  ["/dashboard/audit", "Journal d'audit", "Plus"],
])("marks the current item on %s", (url, inSidebar, inBar) => {
  renderShell("fr", url);
  expect(currentItems(nav(TEXT.fr.sidebar))).toEqual([inSidebar]);
  expect(currentItems(nav(TEXT.fr.bar))).toEqual([inBar]);
});

describe("mobile menu", () => {
  async function openMenu() {
    renderShell();
    const trigger = screen.getByRole("button", { name: "Plus" });
    expect(trigger).toHaveAttribute("aria-expanded", "false");
    await userEvent.click(trigger);
    const dialog = screen.getByRole("dialog");
    expect(trigger).toHaveAttribute("aria-expanded", "true");
    expect(dialog).toHaveFocus();
    return { trigger, dialog };
  }

  it.each([
    ["Escape", () => userEvent.keyboard("{Escape}")],
    ["the backdrop", () => userEvent.click(screen.getByTestId("more-backdrop"))],
    [
      "its button",
      () => userEvent.click(screen.getByRole("button", { name: "Fermer" })),
    ],
  ])("closes with %s and gives the focus back", async (_, close) => {
    const { trigger } = await openMenu();
    await close();
    expect(screen.queryByRole("dialog")).toBeNull();
    expect(trigger).toHaveAttribute("aria-expanded", "false");
    expect(trigger).toHaveFocus();
  });

  it("keeps the focus inside", async () => {
    const { dialog } = await openMenu();
    const last = within(dialog).getByRole("button", { name: "Déconnexion" });
    await userEvent.tab({ shift: true });
    expect(last).toHaveFocus();
    await userEvent.tab();
    expect(within(dialog).getByRole("button", { name: "Fermer" })).toHaveFocus();
    await userEvent.tab({ shift: true });
    expect(last).toHaveFocus();
  });

  it("closes when it opens a page, and when going back", async () => {
    const { trigger, dialog } = await openMenu();
    await userEvent.click(within(dialog).getByRole("link", { name: "Équipe" }));
    expect(currentUrl()).toBe("/dashboard/team");
    expect(screen.queryByRole("dialog")).toBeNull();

    await userEvent.click(trigger);
    expect(screen.getByRole("dialog")).toBeVisible();
    goBack();
    expect(currentUrl()).toBe("/dashboard");
    expect(screen.queryByRole("dialog")).toBeNull();
  });
});

it("signs out from the sidebar and from the mobile menu", async () => {
  renderShell("fr", "/dashboard/team");
  await userEvent.click(screen.getByRole("button", { name: "Déconnexion" }));
  expect(signOut).toHaveBeenCalledTimes(1);
  await userEvent.click(screen.getByRole("button", { name: "Plus" }));
  await userEvent.click(
    within(screen.getByRole("dialog")).getByRole("button", {
      name: "Déconnexion",
    }),
  );
  expect(signOut).toHaveBeenCalledTimes(2);
});

it("never shows the waitlist count of another clinic", () => {
  function Share({ count }: { count: number }) {
    useShareWaitlistCount(1, count);
    return null;
  }
  const badge = /4 en attente/;
  visit("/dashboard");
  renderInLanguage(
    "fr",
    <DashboardLayout>
      <Share count={4} />
    </DashboardLayout>,
  );
  expect(screen.getAllByRole("link", { name: badge })).toHaveLength(2);
  cleanup();

  signInAs("OWNER", 2);
  renderInLanguage(
    "fr",
    <DashboardLayout>
      <Share count={4} />
    </DashboardLayout>,
  );
  expect(screen.queryByRole("link", { name: badge })).toBeNull();
});

it.each(["loading", "anonymous", "error"] as const)(
  "has no navigation while the session is %s",
  (status) => {
    vi.mocked(useSession).mockReturnValue({ status });
    visit("/dashboard");
    renderInLanguage("fr", <DashboardLayout>Contenu</DashboardLayout>);
    expect(screen.queryByRole("navigation")).toBeNull();
    expect(screen.getByText("Contenu")).toBeVisible();
  },
);

it("reserves room for the bottom bar only while it is there", () => {
  renderShell();
  expect(document.documentElement).toHaveAttribute("data-bottom-bar");
  cleanup();
  expect(document.documentElement).not.toHaveAttribute("data-bottom-bar");
});
