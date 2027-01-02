import { act, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { Component, type ReactNode } from "react";
import { beforeEach, expect, it, vi } from "vitest";
import AdminStatsPage from "@/app/(site)/admin/stats/page";
import SiteNotFound from "@/app/(site)/not-found";
import { ApiError, getAdminStats, getMe, listWaitlist } from "@/lib/api";
import { signIn } from "@/lib/session";
import { deliveryStats } from "@/test/adminDeliveryStats";
import { currentUrl, visit } from "@/test/navigation";
import { renderInLanguage } from "@/test/renderInLanguage";
import type { AdminStatsResponse, AdminStatsWindow } from "@/types/api";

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

function stats(window: AdminStatsWindow = "7d", empty = false): AdminStatsResponse {
  return {
    generatedAt: "2026-12-30T15:00:00Z",
    totals: { realClinics: 0, internalClinics: 0, activeDemoClinics: 0 },
    demoSessions: { last7Days: 0, last30Days: 0, daily: [] },
    realClinics: [],
    internalClinics: [],
    ...deliveryStats(window, empty),
  };
}

class Boundary extends Component<{ children: ReactNode }, { caught: boolean }> {
  state = { caught: false };
  static getDerivedStateFromError() {
    return { caught: true };
  }
  render() {
    return this.state.caught ? <SiteNotFound /> : this.props.children;
  }
}

beforeEach(async () => {
  vi.clearAllMocks();
  visit("/admin/stats");
  getStats
    .mockReset()
    .mockImplementation(async (_, window = "7d") => stats(window));
  vi.mocked(listWaitlist).mockReturnValue(new Promise(() => {}));
  vi.mocked(getMe).mockResolvedValue({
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
  });
  await signIn();
});

function renderPage(lang: "fr" | "en" = "fr") {
  renderInLanguage(
    lang,
    <Boundary>
      <AdminStatsPage />
    </Boundary>,
  );
}

const clean = (text: string | null | undefined) =>
  (text ?? "").replace(/\s/g, " ");

function respond(value: unknown) {
  getStats.mockResolvedValueOnce(value as AdminStatsResponse);
}

it.each([
  {
    lang: "fr" as const,
    period: "Période",
    seven: "7 jours",
    thirty: "30 jours",
    sms: "Délai de livraison des SMS",
    metrics: [
      "Délai médian (p50)",
      "95e centile (p95)",
      "Livrés en 30 secondes ou moins",
      "Part des échecs",
    ],
    values: ["11 s", "20,9 s", "85,7 %", "4,8 %"],
    fill: "Remplissage des créneaux annulés",
    fillMetrics: [
      "Taux de remplissage — annulation 2 h ou plus à l'avance",
      "Taux de remplissage — annulations admissibles",
    ],
    fillValues: ["50 %", "75 %"],
    target: "Objectif : 40 %",
    hour: "Par heure de la journée",
    lead: "Par délai avant le rendez-vous",
    firstHour: "0 h",
    lastHour: "23 h",
    row9: ["9 h", "5", "3", "60 %"],
    row0: ["0 h", "0", "0", "—"],
    leads: [
      "Moins de 2 h",
      "De 2 h à moins de 6 h",
      "De 6 h à moins de 24 h",
      "24 h ou plus",
    ],
  },
  {
    lang: "en" as const,
    period: "Period",
    seven: "7 days",
    thirty: "30 days",
    sms: "SMS delivery time",
    metrics: [
      "Median time (p50)",
      "95th percentile (p95)",
      "Delivered in 30 seconds or less",
      "Share of failures",
    ],
    values: ["11 s", "20.9 s", "85.7%", "4.8%"],
    fill: "Filling of cancelled slots",
    fillMetrics: [
      "Fill rate — cancelled 2 h or more ahead",
      "Fill rate — eligible cancellations",
    ],
    fillValues: ["50%", "75%"],
    target: "Target: 40%",
    hour: "By hour of day",
    lead: "By time before the appointment",
    firstHour: "00:00",
    lastHour: "23:00",
    row9: ["09:00", "5", "3", "60%"],
    row0: ["00:00", "0", "0", "—"],
    leads: [
      "Less than 2 h",
      "2 h to less than 6 h",
      "6 h to less than 24 h",
      "24 h or more",
    ],
  },
])("shows SMS latency and cancellations ($lang)", async (c) => {
  renderPage(c.lang);
  const sms = await screen.findByRole("region", { name: c.sms });
  const fill = screen.getByRole("region", { name: c.fill });
  const metric = (region: HTMLElement, label: string) =>
    clean(within(region).getByText(label, { selector: "dt" }).nextElementSibling?.textContent);
  expect(c.metrics.map((label) => metric(sms, label))).toEqual(c.values);
  expect(c.fillMetrics.map((label) => metric(fill, label))).toEqual(c.fillValues);
  expect(clean(fill.textContent)).toContain(c.target);

  const hours = within(fill).getByRole("table", { name: c.hour });
  const hourRows = within(hours).getAllByRole("row").slice(1);
  expect(hourRows).toHaveLength(24);
  const cells = (row: HTMLElement) =>
    [...row.children].map((cell) => clean(cell.textContent));
  expect(hourRows[0].children[0]).toHaveTextContent(c.firstHour);
  expect(hourRows[23].children[0]).toHaveTextContent(c.lastHour);
  expect(cells(hourRows[0])).toEqual(c.row0);
  expect(cells(hourRows[9])).toEqual(c.row9);

  const leads = within(fill).getByRole("table", { name: c.lead });
  expect(
    within(leads)
      .getAllByRole("rowheader")
      .map((cell) => cell.textContent),
  ).toEqual(c.leads);
  for (const table of [hours, leads]) {
    expect(table.parentElement).toHaveClass("overflow-x-auto");
    expect(table.parentElement).toHaveAttribute("tabindex", "0");
  }

  const group = screen.getByRole("group", { name: c.period });
  expect(within(group).getByRole("button", { name: c.seven })).toHaveAttribute(
    "aria-pressed",
    "true",
  );
  await userEvent.click(within(group).getByRole("button", { name: c.thirty }));
  await waitFor(() =>
    expect(getStats).toHaveBeenLastCalledWith(expect.any(AbortSignal), "30d"),
  );
  expect(
    await screen.findByRole("button", { name: c.thirty, pressed: true }),
  ).toBeVisible();
});

it.each([
  ["fr", "Pas encore de données", "Délai de livraison des SMS", "Remplissage des créneaux annulés"],
  ["en", "No data yet", "SMS delivery time", "Filling of cancelled slots"],
] as const)("shows no data yet when both sections are empty (%s)", async (lang, empty, sms, fill) => {
  respond(stats("7d", true));
  renderPage(lang);
  for (const name of [sms, fill]) {
    const region = await screen.findByRole("region", { name });
    expect(within(region).getByText(empty)).toBeVisible();
  }
  expect(screen.queryByRole("table")).toBeNull();
});

it("keeps showing the failed share when every final SMS failed", async () => {
  const data = stats();
  data.smsLatency = {
    ...deliveryStats("7d", true).smsLatency,
    under30sPct: 0,
    failedPct: 100,
  };
  data.fillByCancellation.byHour[9] = {
    hour: 9,
    cancelled: 0,
    filled: 0,
    fillRatePct: null,
  };
  data.fillByCancellation.fillRateGe2hEligiblePct = null;
  data.fillByCancellation.eligibleCancelled = 0;
  respond(data);
  renderPage();
  const sms = await screen.findByRole("region", { name: "Délai de livraison des SMS" });
  const value = (region: HTMLElement, label: string) =>
    clean(within(region).getByText(label, { selector: "dt" }).nextElementSibling?.textContent);
  expect(value(sms, "Délai médian (p50)")).toBe("—");
  expect(value(sms, "95e centile (p95)")).toBe("—");
  expect(value(sms, "Livrés en 30 secondes ou moins")).toBe("0 %");
  expect(value(sms, "Part des échecs")).toBe("100 %");
  const fill = screen.getByRole("region", { name: "Remplissage des créneaux annulés" });
  expect(value(fill, "Taux de remplissage — annulations admissibles")).toBe("—");
});

it("refetches for each window, keeps the chosen one on refresh and ignores older answers", async () => {
  renderPage();
  await screen.findByRole("region", { name: "Délai de livraison des SMS" });
  expect(getStats).toHaveBeenLastCalledWith(expect.any(AbortSignal), "7d");

  let resolveMonth: (data: AdminStatsResponse) => void = () => {};
  getStats.mockReturnValueOnce(
    new Promise((resolve) => {
      resolveMonth = resolve;
    }),
  );
  const group = screen.getByRole("group", { name: "Période" });
  await userEvent.click(within(group).getByRole("button", { name: "30 jours" }));
  expect(
    screen.queryByRole("region", { name: "Délai de livraison des SMS" }),
  ).toBeNull();

  await userEvent.click(within(group).getByRole("button", { name: "7 jours" }));
  await screen.findByRole("region", { name: "Délai de livraison des SMS" });
  const late = stats("30d");
  late.smsLatency.p50Ms = 99000;
  await act(async () => resolveMonth(late));
  expect(screen.queryByText("99 s")).toBeNull();
  expect(within(group).getByRole("button", { name: "7 jours" })).toHaveAttribute(
    "aria-pressed",
    "true",
  );

  const month = stats("30d");
  month.smsLatency.p50Ms = 15000;
  respond(month);
  await userEvent.click(within(group).getByRole("button", { name: "30 jours" }));
  expect(await screen.findByText(/^15\ss$/)).toBeVisible();
  await userEvent.click(screen.getByRole("button", { name: "Actualiser" }));
  await waitFor(() =>
    expect(getStats).toHaveBeenLastCalledWith(expect.any(AbortSignal), "30d"),
  );
  await screen.findByRole("region", { name: "Délai de livraison des SMS" });
});

type Mutable = {
  smsLatency: Mutable;
  fillByCancellation: Mutable;
  byHour: (Mutable | null)[];
  byLeadTime: Mutable[];
  p50Ms: unknown;
  failedPct?: unknown;
  under30sPct: unknown;
  filled: unknown;
  window: unknown;
  hour: unknown;
  bucket: unknown;
  fillRateGe2hEligiblePct: unknown;
  realClinics?: unknown;
};

const malformed: [string, (data: Mutable) => unknown][] = [
  ["null response", () => null],
  ["array response", () => []],
  ["missing SMS section", (d) => { Reflect.deleteProperty(d, "smsLatency"); return d; }],
  ["missing cancellation section", (d) => { Reflect.deleteProperty(d, "fillByCancellation"); return d; }],
  ["latency as text", (d) => { d.smsLatency.p50Ms = "11000"; return d; }],
  ["missing nullable field", (d) => { delete d.smsLatency.failedPct; return d; }],
  ["percentage out of range", (d) => { d.smsLatency.under30sPct = 101; return d; }],
  ["negative count", (d) => { d.fillByCancellation.filled = -1; return d; }],
  ["wrong window", (d) => { d.fillByCancellation.window = "30d"; return d; }],
  ["missing hour", (d) => { d.fillByCancellation.byHour.pop(); return d; }],
  ["duplicate hour", (d) => { d.fillByCancellation.byHour[1]!.hour = 0; return d; }],
  ["null table row", (d) => { d.fillByCancellation.byHour[2] = null; return d; }],
  ["unknown lead-time bucket", (d) => { d.fillByCancellation.byLeadTime[0].bucket = "OTHER"; return d; }],
  ["eligible rate as boolean", (d) => { d.fillByCancellation.fillRateGe2hEligiblePct = true; return d; }],
  ["clinic list missing", (d) => { delete d.realClinics; return d; }],
];

it.each(malformed)("rejects a malformed response: %s", async (_, change) => {
  respond(change(stats() as unknown as Mutable));
  renderPage();
  expect(await screen.findByRole("alert")).toHaveTextContent(
    "La page a reçu une réponse inattendue. Réessayez.",
  );
  expect(document.body).not.toHaveTextContent(/admin|statisti/i);
  expect(screen.queryByRole("region", { name: "Délai de livraison des SMS" })).toBeNull();
  await userEvent.click(screen.getByRole("button", { name: "Réessayer" }));
  expect(
    await screen.findByRole("region", { name: "Délai de livraison des SMS" }),
  ).toBeVisible();
  expect(screen.queryByRole("alert")).toBeNull();
});

it("shows the invalid response error in English and retries the selected window", async () => {
  renderPage("en");
  await screen.findByRole("region", { name: "SMS delivery time" });
  respond({ ...stats("30d"), smsLatency: null });
  await userEvent.click(screen.getByRole("button", { name: "30 days" }));
  expect(await screen.findByRole("alert")).toHaveTextContent(
    "The page received an unexpected response. Try again.",
  );
  expect(screen.queryByRole("region", { name: "SMS delivery time" })).toBeNull();
  const alertGroup = screen.getByRole("alert").parentElement!;
  await userEvent.click(within(alertGroup).getByRole("button", { name: "Try again" }));
  expect(await screen.findByRole("region", { name: "SMS delivery time" })).toBeVisible();
  expect(getStats).toHaveBeenLastCalledWith(expect.any(AbortSignal), "30d");
});

it.each([401, 404])("keeps the existing behavior when changing window returns %s", async (status) => {
  const log = vi.spyOn(console, "error").mockImplementation(() => {});
  try {
    renderPage();
    await screen.findByRole("region", { name: "Délai de livraison des SMS" });
    getStats.mockRejectedValueOnce(new ApiError(status, null, "Oops"));
    await userEvent.click(screen.getByRole("button", { name: "30 jours" }));
    if (status === 401) {
      await waitFor(() => expect(currentUrl()).toBe("/login?next=/admin/stats"));
    } else {
      expect(
        await screen.findByRole("heading", { name: "Cette page est introuvable" }),
      ).toBeVisible();
    }
    expect(screen.queryByRole("region", { name: "Délai de livraison des SMS" })).toBeNull();
  } finally {
    log.mockRestore();
  }
});

it.each([
  ["fr", "Heure de l'annulation dans le fuseau horaire de l'établissement."],
  ["en", "Hour of the cancellation in the business's time zone."],
] as const)("shows the business time zone for cancellations (%s)", async (lang, expected) => {
  renderPage(lang);
  const note = await screen.findByText(expected, { exact: true });
  expect(note).toBeVisible();
  expect(note.textContent).toBe(expected);
});

it("requests the selected window without an admin token", async () => {
  const actual = await vi.importActual<typeof import("@/lib/api")>("@/lib/api");
  const fetchMock = vi.fn(async (url: string, init: RequestInit) => {
    void url;
    void init;
    return Response.json(stats());
  });
  vi.stubGlobal("fetch", fetchMock);
  try {
    await actual.getAdminStats();
    await actual.getAdminStats(undefined, "30d");
    expect(
      fetchMock.mock.calls.map(([url]) => {
        const parsed = new URL(url);
        return parsed.pathname + parsed.search;
      }),
    ).toEqual([
      "/api/admin/stats?window=7d",
      "/api/admin/stats?window=30d",
    ]);
    for (const [, init] of fetchMock.mock.calls) {
      expect(new Headers(init.headers).has("X-Admin-Token")).toBe(false);
    }
  } finally {
    vi.unstubAllGlobals();
  }
});
