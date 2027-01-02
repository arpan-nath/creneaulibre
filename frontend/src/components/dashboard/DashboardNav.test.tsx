import { act, cleanup, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import DashboardLayout from "@/app/(site)/dashboard/layout";
import { listWaitlist } from "@/lib/api";
import { signOut, useSession, type Session } from "@/lib/session";
import { renderInLanguage } from "@/test/renderInLanguage";
import { currentUrl, goBack, visit } from "@/test/navigation";
import type { UserRole } from "@/types/api";
import { useShareWaitlistCount } from "./WaitlistCount";

vi.mock("next/navigation", () => import("@/test/navigation"));
vi.mock("next/link", () => import("@/test/navigation"));
vi.mock("@/lib/api", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/api")>()),
  listWaitlist: vi.fn(),
}));
vi.mock("@/lib/session", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/session")>()),
  useSession: vi.fn(),
  signOut: vi.fn(async () => {}),
}));

const TEXT = {
  fr: {
    sidebar: "Pages de l'établissement",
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
    sidebar: "Business pages",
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
      adminAccount: false,
      address: null,
      phone: null,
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

/** jsdom has no matchMedia: a small screen that can become a large one. */
let desktop: EventTarget & { matches: boolean };

beforeEach(() => {
  vi.clearAllMocks();
  signInAs("OWNER");
  vi.mocked(listWaitlist).mockReturnValue(new Promise(() => {}));
  desktop = Object.assign(new EventTarget(), { matches: false });
  vi.stubGlobal("matchMedia", () => desktop);
});

afterEach(() => {
  vi.unstubAllGlobals();
  document.body.style.overflow = "";
});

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

  it.each([
    ["Escape", () => userEvent.keyboard("{Escape}")],
    ["the backdrop", () => userEvent.click(screen.getByTestId("more-backdrop"))],
    [
      "its button",
      () => userEvent.click(screen.getByRole("button", { name: "Fermer" })),
    ],
    ["a navigation", async () => visit("/dashboard/team")],
    ["unmounting", async () => cleanup()],
  ])("locks the page scroll until closed by %s", async (_, close) => {
    document.body.style.overflow = "clip";
    await openMenu();
    expect(document.body.style.overflow).toBe("hidden");
    await close();
    expect(screen.queryByRole("dialog")).toBeNull();
    expect(document.body.style.overflow).toBe("clip");
  });

  it("does not leave the page locked when the screen becomes large", async () => {
    await openMenu();
    act(() => {
      desktop.matches = true;
      desktop.dispatchEvent(new Event("change"));
    });
    expect(screen.queryByRole("dialog")).toBeNull();
    expect(document.body.style.overflow).toBe("");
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

it.each([
  [0, null],
  [3, "3"],
])("has a badge only when people are waiting (%i)", (count, badge) => {
  function Share() {
    useShareWaitlistCount(1, count);
    return null;
  }
  visit("/dashboard");
  renderInLanguage(
    "fr",
    <DashboardLayout>
      <Share />
    </DashboardLayout>,
  );
  for (const [root, label] of [
    [nav(TEXT.fr.sidebar), "Liste d'attente"],
    [nav(TEXT.fr.bar), "Attente"],
  ] as const) {
    const link = within(root).getByRole("link", { name: new RegExp(label) });
    expect(link.textContent).toBe(
      badge ? `${label}${badge}, ${badge} en attente` : label,
    );
  }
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

it("shows the waitlist count when landing on a sub-page", async () => {
  vi.mocked(listWaitlist).mockResolvedValue([
    {
      id: 1,
      clinicId: 1,
      serviceId: 1,
      patientName: "Patient",
      patientEmail: "patient@example.com",
      patientPhone: null,
      notifyChannel: "EMAIL",
      status: "WAITING",
      createdAt: "2026-12-20T15:00:00Z",
    },
  ]);
  renderShell("fr", "/dashboard/team");
  expect(
    await screen.findAllByRole(
      "link",
      { name: /1 en attente/ },
      // The default of 1 s can be too short on a busy machine.
      { timeout: 4_000 },
    ),
  ).toHaveLength(2);
  expect(listWaitlist).toHaveBeenCalledTimes(1);
});

it.each(["loading", "anonymous", "error"] as const)(
  "does not read the waitlist while the session is %s",
  (status) => {
    vi.mocked(useSession).mockReturnValue({ status });
    renderShell("fr", "/dashboard/team");
    expect(listWaitlist).not.toHaveBeenCalled();
  },
);
