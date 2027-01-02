import { act, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { Component, type ReactNode } from "react";
import { beforeEach, expect, it, vi } from "vitest";
import DashboardLayout from "@/app/(site)/dashboard/layout";
import AdminStatsPage, { metadata } from "@/app/(site)/admin/stats/page";
import SiteNotFound from "@/app/(site)/not-found";
import { Footer } from "@/components/Footer";
import { RouteEffects } from "@/components/RouteEffects";
import { ApiError, getAdminStats, getMe, listWaitlist } from "@/lib/api";
import { refreshSession, signIn } from "@/lib/session";
import { deliveryStats } from "@/test/adminDeliveryStats";
import { currentUrl, visit } from "@/test/navigation";
import { renderInLanguage } from "@/test/renderInLanguage";
import type {
  AdminClinicStats,
  AdminStatsResponse,
  MeResponse,
} from "@/types/api";

vi.mock("@/lib/api", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/api")>()),
  getAdminStats: vi.fn(),
  getMe: vi.fn(),
  listWaitlist: vi.fn(),
}));
vi.mock("next/link", () => import("@/test/navigation"));
vi.mock("next/navigation", async () => ({
  ...(await import("@/test/navigation")),
  notFound: () => {
    throw new Error("NOT_FOUND");
  },
}));

const getStats = vi.mocked(getAdminStats);

const ME: MeResponse = {
  clinicId: 1,
  clinicSlug: "clinique-test",
  clinicName: "Clinique Test",
  email: "test@example.com",
  role: "OWNER",
  subscriptionPlan: "SOLO",
  subscriptionStatus: "ACTIVE",
  trialEndsAt: null,
  adminAccount: false,
  address: null,
  phone: null,
};

const REAL: AdminClinicStats = {
  id: 4,
  name: "Clinique Réelle",
  slug: "clinique-reelle",
  // Still December 1 in Toronto.
  createdAt: "2026-12-02T03:00:00Z",
  plan: "SOLO",
  subscriptionStatus: "TRIALING",
  users: 1,
  services: 2,
  slots: 5,
  waitlistEntries: 3,
  offersSent: 1234,
  offersClaimed: 6,
  lastActivityAt: "2026-12-30T04:00:00Z",
};
/**
 * In the order of the API, the latest activity first. No other column is in
 * ascending or descending order, so sorting by any of them would show.
 */
const REAL_CLINICS: AdminClinicStats[] = [
  REAL,
  {
    id: 9,
    name: "Clinique Villeray",
    slug: "clinique-villeray",
    createdAt: "2026-10-05T14:00:00Z",
    plan: "CLINIC",
    subscriptionStatus: "ACTIVE",
    users: 2,
    services: 4,
    slots: 9,
    waitlistEntries: 0,
    offersSent: 0,
    offersClaimed: 0,
    lastActivityAt: "2026-12-29T16:00:00Z",
  },
  {
    id: 2,
    name: "Clinique Ahuntsic",
    slug: "clinique-ahuntsic",
    createdAt: "2026-12-20T14:00:00Z",
    plan: "TRIAL",
    subscriptionStatus: "CANCELED",
    users: 1,
    services: 0,
    slots: 1,
    waitlistEntries: 8,
    offersSent: 2000,
    offersClaimed: 9,
    lastActivityAt: "2026-12-28T16:00:00Z",
  },
];
const INTERNAL: AdminClinicStats = {
  ...REAL,
  id: 1,
  name: "Clinique Interne",
  slug: "clinique-interne",
  plan: null,
  subscriptionStatus: null,
};
const INTERNAL_CLINICS: AdminClinicStats[] = [
  INTERNAL,
  {
    ...INTERNAL,
    id: 7,
    name: "Clinique Bêta",
    slug: "clinique-beta",
    lastActivityAt: "2026-12-15T16:00:00Z",
  },
];
/** December 1 to 30: 16 sessions in the last 7 days, 18 in all. */
const DAILY = [
  0, 0, 0, 0, 0, 0, 0, 0, 0, 2, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
  3, 3, 3, 2, 2, 0, 3,
].map((sessions, index) => ({
  date: `2026-12-${String(index + 1).padStart(2, "0")}`,
  sessions,
}));
const STATS: AdminStatsResponse = {
  generatedAt: "2026-12-30T15:00:00Z",
  totals: { realClinics: 3, internalClinics: 2, activeDemoClinics: 9 },
  demoSessions: {
    last7Days: 16,
    last30Days: 18,
    daily: DAILY,
  },
  realClinics: REAL_CLINICS,
  internalClinics: INTERNAL_CLINICS,
  ...deliveryStats("7d", true),
};

/** Stands in for the not-found boundary of Next. */
class NotFoundBoundary extends Component<
  { children: ReactNode },
  { caught: boolean }
> {
  state = { caught: false };
  static getDerivedStateFromError(error: unknown) {
    if (error instanceof Error && error.message === "NOT_FOUND") {
      return { caught: true };
    }
    throw error;
  }
  render() {
    return this.state.caught ? <SiteNotFound /> : this.props.children;
  }
}

function renderPage(lang: "fr" | "en" = "fr") {
  renderInLanguage(
    lang,
    <>
      {/* In the root layout, so kept when the not-found boundary replaces the page. */}
      <RouteEffects />
      <NotFoundBoundary>
        <AdminStatsPage />
      </NotFoundBoundary>
    </>,
  );
}

const DEFAULT_TITLE = "CréneauLibre | Vos rendez-vous annulés trouvent preneur";
const NOT_FOUND_TITLE = "Page introuvable | CréneauLibre";

const failure = (status: number) => new ApiError(status, null, "Oops");
const button = (name: string) => screen.getByRole("button", { name });
const loaded = (title = "Statistiques") =>
  screen.findByRole("heading", { level: 1, name: title });

beforeEach(async () => {
  vi.clearAllMocks();
  visit("/admin/stats");
  getStats.mockReset().mockResolvedValue(STATS);
  vi.mocked(listWaitlist).mockReturnValue(new Promise(() => {}));
  vi.mocked(getMe).mockResolvedValue(ME);
  await signIn();
});

it.each([
  [
    "fr",
    "Statistiques",
    ["Établissements réels", "Établissements internes / tests", "Démos actives"],
    ["7 derniers jours", "30 derniers jours"],
    /^Données générées le mercredi 30 décembre 2026.* 10\sh\s00 HNE$/,
    ["Clinique Réelle", "1 déc. 2026", "SoloEssai gratuit", "1", "2", "5", "3", "1 234", "6", "29 déc. 2026"],
  ],
  [
    "en",
    "Statistics",
    ["Real businesses", "Internal / test businesses", "Active demos"],
    ["Last 7 days", "Last 30 days"],
    /^Generated on Wednesday, December 30, 2026.* 10:00 a\.m\. EST$/,
    ["Clinique Réelle", "Dec 1, 2026", "SoloFree trial", "1", "2", "5", "3", "1,234", "6", "Dec 29, 2026"],
  ],
] as const)(
  "shows the figures, with dates in Toronto (%s)",
  async (lang, title, totals, periods, generated, row) => {
    renderPage(lang);
    await loaded(title);
    const value = (label: string) =>
      screen.getByText(label, { selector: "dt" }).nextElementSibling;
    expect(totals.map((label) => value(label)?.textContent)).toEqual(["3", "2", "9"]);
    expect(periods.map((label) => value(label)?.textContent)).toEqual(["16", "18"]);
    expect(screen.getByText(generated)).toBeVisible();

    const region = screen.getByRole("region", {
      name: new RegExp(`^(Tableau|Scrollable).*: ${totals[0]}$`),
    });
    expect(region).toHaveAttribute("tabindex", "0");
    const table = within(region).getByRole("table", { name: totals[0] });
    const cells = within(table).getAllByRole("row")[1].children;
    expect(
      [...cells].map((cell) => cell.textContent?.replace(/\s/g, " ")),
    ).toEqual(row);
    await waitFor(() =>
      expect(document.title).toBe(`${title} | CréneauLibre`),
    );
  },
);

it("shows the 30 days in the chart, with 0 for those without a session", async () => {
  renderPage();
  await loaded();
  expect(
    screen.getByRole("img", {
      name: /^Diagramme .* du 1 déc\. au 30 déc\. \(maximum\s: 3 par jour\)$/,
    }),
  ).toBeVisible();
  const bars = [...document.querySelectorAll<HTMLElement>("[data-bar]")];
  expect(bars.map((bar) => bar.dataset.bar)).toEqual(
    DAILY.map(({ date }) => date),
  );
  // Out of 4, the top of the axis.
  expect(bars.at(-1)?.style.height).toBe("75%");
  expect(bars.filter((bar) => bar.style.height === "0%")).toHaveLength(23);
  const empty = screen.getByText("Mardi 29 décembre");
  expect(empty.nextElementSibling).toHaveTextContent(/^0$/);
});

it("keeps the internal clinics collapsed, with a dash without a subscription", async () => {
  renderPage();
  await loaded();
  const summary = screen.getByText("Établissements internes / tests", {
    selector: "summary *",
  });
  const details = summary.closest("details");
  expect(details).not.toHaveAttribute("open");
  expect(screen.getByText("Clinique Interne")).not.toBeVisible();

  await userEvent.click(summary);
  expect(details).toHaveAttribute("open");
  const cells = screen.getByText("Clinique Interne").closest("tr")?.children;
  expect(cells?.[2]).toHaveTextContent(/^—$/);
  expect(cells?.[9]).toHaveTextContent("29 déc. 2026");
});

// Any sort in the browser would change at least one of the two orders.
it.each([
  ["as sent", (clinics: AdminClinicStats[]) => clinics],
  ["reversed", (clinics: AdminClinicStats[]) => clinics.toReversed()],
])("keeps the clinics in the order of the API (%s)", async (_, order) => {
  const realClinics = order(REAL_CLINICS);
  const internalClinics = order(INTERNAL_CLINICS);
  getStats.mockResolvedValue({ ...STATS, realClinics, internalClinics });
  renderPage();
  await loaded();
  await userEvent.click(
    screen.getByText("Établissements internes / tests", { selector: "summary *" }),
  );
  const names = (table: string) =>
    within(screen.getByRole("table", { name: table }))
      .getAllByRole("rowheader")
      .map((cell) => cell.textContent);
  expect(names("Établissements réels")).toEqual(realClinics.map((c) => c.name));
  expect(names("Établissements internes / tests")).toEqual(
    internalClinics.map((c) => c.name),
  );
});

it("never sends the X-Admin-Token header, reserved for servers", async () => {
  const actual = await vi.importActual<typeof import("@/lib/api")>("@/lib/api");
  getStats.mockImplementation(actual.getAdminStats);
  vi.mocked(getMe).mockImplementation(actual.getMe);
  const fetchMock = vi.fn(async (url: string, init: RequestInit) => {
    void init;
    return Response.json(url.endsWith("/admin/stats?window=7d") ? STATS : ME);
  });
  vi.stubGlobal("fetch", fetchMock);
  try {
    await signIn();
    renderPage();
    await loaded();
    await userEvent.click(button("Actualiser"));
    await waitFor(() => expect(button("Actualiser")).toBeEnabled());
  } finally {
    vi.unstubAllGlobals();
  }
  const paths = fetchMock.mock.calls.map(([url]) => new URL(url).pathname);
  expect(paths).toEqual(["/api/auth/me", "/api/admin/stats", "/api/admin/stats"]);
  for (const [, init] of fetchMock.mock.calls) {
    // Headers ignores the case of the names.
    expect(new Headers(init.headers).has("X-Admin-Token")).toBe(false);
    expect(init.credentials).toBe("include");
  }
});

it.each([
  ["fr", "Statistiques", "Aucun établissement réel pour l'instant", "Aucun établissement interne ou de test."],
  ["en", "Statistics", "No real businesses yet", "No internal or test businesses."],
] as const)("says that there are no clinics (%s)", async (lang, title, real, internal) => {
  getStats.mockResolvedValue({
    ...STATS,
    totals: { ...STATS.totals, realClinics: 0, internalClinics: 0 },
    realClinics: [],
    internalClinics: [],
  });
  renderPage(lang);
  await loaded(title);
  expect(screen.getByText(real)).toBeVisible();
  expect(screen.getByText(internal)).toBeInTheDocument();
  expect(screen.queryByRole("table")).toBeNull();
});

it.each([404, 403])("is a page that does not exist on a %s", async (status) => {
  // React reports the errors that reach a boundary.
  const log = vi.spyOn(console, "error").mockImplementation(() => {});
  getStats.mockRejectedValue(failure(status));
  renderPage();
  expect(
    await screen.findByRole("heading", { name: "Cette page est introuvable" }),
  ).toBeVisible();
  expect(document.body).not.toHaveTextContent(/admin|statisti/i);
  await waitFor(() => expect(document.title).toBe(NOT_FOUND_TITLE));
  expect(currentUrl()).toBe("/admin/stats");
  log.mockRestore();
});

it("names nothing before the API has answered, nor after a failure", async () => {
  let fail: (cause: unknown) => void = () => {};
  getStats.mockReturnValue(new Promise((_, reject) => (fail = reject)));
  renderPage();
  expect(screen.getByRole("status")).toHaveTextContent("Chargement…");
  expect(document.body).not.toHaveTextContent(/admin|statisti/i);
  expect(document.title).toBe(DEFAULT_TITLE);
  await act(async () => fail(failure(500)));
  expect(screen.getByRole("alert")).toBeVisible();
  expect(document.body).not.toHaveTextContent(/admin|statisti/i);
  expect(document.title).toBe(DEFAULT_TITLE);
});

it("sends an anonymous visitor to /login, without reading the figures", async () => {
  vi.mocked(getMe).mockRejectedValue(failure(401));
  await refreshSession();
  renderPage();
  await waitFor(() => expect(currentUrl()).toBe("/login?next=/admin/stats"));
  expect(getStats).not.toHaveBeenCalled();
});

it("ends the session on a 401, which leads to /login and back", async () => {
  getStats.mockRejectedValue(failure(401));
  renderPage();
  await waitFor(() => expect(currentUrl()).toBe("/login?next=/admin/stats"));
});

it("reads the figures again, and keeps the old ones meanwhile", async () => {
  renderPage();
  await loaded();
  let resolve: (stats: AdminStatsResponse) => void = () => {};
  getStats.mockReturnValueOnce(new Promise((done) => (resolve = done)));
  await userEvent.click(button("Actualiser"));
  expect(getStats).toHaveBeenCalledTimes(2);
  expect(button("Actualisation…")).toBeDisabled();
  expect(screen.getByText("Clinique Réelle")).toBeVisible();

  await act(async () =>
    resolve({
      ...STATS,
      realClinics: [{ ...REAL, name: "Nouvelle" }, ...REAL_CLINICS.slice(1)],
    }),
  );
  expect(screen.getByText("Nouvelle")).toBeVisible();
  expect(button("Actualiser")).toBeEnabled();
});

it("keeps the figures when a refresh fails", async () => {
  renderPage();
  await loaded();
  getStats.mockRejectedValueOnce(failure(500));
  await userEvent.click(button("Actualiser"));
  expect(await screen.findByText(/^L'actualisation a échoué/)).toBeVisible();
  expect(screen.getByText("Clinique Réelle")).toBeVisible();

  await userEvent.click(button("Actualiser"));
  await waitFor(() => expect(screen.queryByRole("alert")).toBeNull());
});

it.each([
  [0, /^Impossible de charger cette page/],
  [500, /^Impossible de charger cette page/],
  [429, /^Trop de/],
])("offers to retry when the first read fails (%s)", async (status, message) => {
  getStats.mockRejectedValueOnce(failure(status));
  renderPage();
  expect(await screen.findByText(message)).toBeVisible();
  await userEvent.click(button("Réessayer"));
  await loaded();
  expect(getStats).toHaveBeenCalledTimes(2);
});

it("is not indexed, and its metadata does not name it", () => {
  expect(metadata.robots).toEqual({ index: false, follow: false });
  expect(metadata.title).toBeUndefined();
});

it("has no link in the header, the footer or the dashboard", async () => {
  vi.stubGlobal("matchMedia", () =>
    Object.assign(new EventTarget(), { matches: false }),
  );
  visit("/dashboard");
  renderInLanguage(
    "fr",
    <>
      <DashboardLayout>Contenu</DashboardLayout>
      <Footer />
    </>,
  );
  await userEvent.click(button("Plus"));
  const hrefs = [...document.querySelectorAll("a")].map((link) =>
    link.getAttribute("href"),
  );
  expect(hrefs).toContain("/dashboard/audit");
  expect(hrefs.filter((href) => href?.includes("admin"))).toEqual([]);
  vi.unstubAllGlobals();
});
