import { act, cleanup, fireEvent, screen, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import DashboardLayout from "@/app/(site)/dashboard/layout";
import DashboardPage from "@/app/(site)/dashboard/page";
import type { Lang } from "@/i18n/dictionaries";
import {
  ApiError,
  createService,
  DEFAULT_BUSY_DELAY_MS,
  DEFAULT_RATE_LIMIT_DELAY_MS,
  getBilling,
  getServices,
  getSlotDeliveries,
  listSlotOffers,
  listSlots,
  listWaitlist,
} from "@/lib/api";
import { refreshSession, useSession } from "@/lib/session";
import { OFFER_POLL_MS } from "@/lib/useOfferPolling";
import { visit } from "@/test/navigation";
import { renderInLanguage } from "@/test/renderInLanguage";
import {
  BUSY_ACTION_TEXTS,
  BUSY_TEXTS,
  SERVICE_BUSY_BODY,
} from "@/test/serviceBusy";
import type { SlotDto } from "@/types/api";

// When the dashboard reads again after a SERVICE_BUSY. The clock is stopped:
// time only passes with advance().
vi.mock("next/navigation", () => import("@/test/navigation"));
vi.mock("next/link", () => import("@/test/navigation"));
vi.mock("@/lib/session", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/session")>()),
  useSession: vi.fn(),
  refreshSession: vi.fn(async () => {}),
}));
vi.mock("@/lib/api", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/api")>()),
  createService: vi.fn(),
  getBilling: vi.fn(),
  getServices: vi.fn(),
  getSlotDeliveries: vi.fn(),
  listSlotOffers: vi.fn(),
  listSlots: vi.fn(),
  listWaitlist: vi.fn(),
}));

const busy = (retryAfterSeconds: number | null = 2) =>
  new ApiError(503, "SERVICE_BUSY", SERVICE_BUSY_BODY.message, {
    retryAfterSeconds,
  });

const NOW = new Date("2026-12-29T15:15:00Z");
const OPEN_SLOT: SlotDto = {
  id: 1,
  clinicId: 1,
  serviceId: 1,
  practitionerName: "Dre Lavoie",
  startsAt: "2026-12-29T19:00:00Z",
  endsAt: "2026-12-29T19:30:00Z",
  status: "OPEN",
};

const TEXTS = {
  fr: {
    retry: "Réessayer",
    refresh: "Actualiser",
    name: "Nom du service",
    duration: "Durée en minutes",
    add: "Ajouter un service",
    addSlot: "Ajouter un créneau",
    refreshingList: "Actualisation de la liste…",
    refreshFailed:
      "L'actualisation a échoué. Les listes affichées ne sont peut-être plus à jour.",
  },
  en: {
    retry: "Try again",
    refresh: "Refresh",
    name: "Service name",
    duration: "Duration in minutes",
    add: "Add a service",
    addSlot: "Add slot",
    refreshingList: "Refreshing the list…",
    refreshFailed: "Refresh failed. The lists shown may be out of date.",
  },
} as const;

let visibility: DocumentVisibilityState;

beforeEach(() => {
  vi.clearAllMocks();
  vi.useFakeTimers({ now: NOW });
  visibility = "visible";
  vi.spyOn(document, "visibilityState", "get").mockImplementation(
    () => visibility,
  );
  vi.mocked(useSession).mockReturnValue({
    status: "authenticated",
    epoch: 1,
    session: {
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
    },
  });
  vi.mocked(getBilling).mockReturnValue(new Promise(() => {}));
  vi.mocked(getSlotDeliveries).mockResolvedValue({
    summary: { pending: 0, sent: 0, delivered: 0, failed: 0 },
    items: [],
  });
  vi.mocked(createService).mockReset();
  vi.mocked(getServices).mockReset().mockResolvedValue([]);
  vi.mocked(listSlots).mockReset().mockResolvedValue([]);
  vi.mocked(listWaitlist).mockReset().mockResolvedValue([]);
  vi.mocked(listSlotOffers).mockReset().mockResolvedValue([]);
});

afterEach(() => {
  cleanup();
  vi.useRealTimers();
  vi.restoreAllMocks();
});

const advance = (ms: number) => act(() => vi.advanceTimersByTimeAsync(ms));
const setVisibility = (next: DocumentVisibilityState) =>
  act(async () => {
    visibility = next;
    document.dispatchEvent(new Event("visibilitychange"));
  });
const click = (name: string | RegExp) =>
  act(async () => fireEvent.click(screen.getByRole("button", { name })));
/** Each full read of the lists reads the services once; a poll does not. */
const expectReads = (times: number) =>
  expect(getServices).toHaveBeenCalledTimes(times);

async function open(lang: Lang = "fr", url = "/dashboard?tab=services") {
  visit(url);
  renderInLanguage(
    lang,
    <DashboardLayout>
      <DashboardPage />
    </DashboardLayout>,
  );
  await advance(0);
}

async function addService(lang: Lang = "fr") {
  const text = TEXTS[lang];
  for (const [label, value] of [
    [text.name, "Nettoyage"],
    [text.duration, "30"],
  ]) {
    fireEvent.change(screen.getByLabelText(label), { target: { value } });
  }
  await click(text.add);
}

describe.each(["fr", "en"] as const)("a busy read (%s)", (lang) => {
  const text = TEXTS[lang];

  it("is done again once, after the delay asked", async () => {
    vi.mocked(listSlots).mockRejectedValueOnce(busy(4));
    await open(lang);
    expect(screen.getByText(BUSY_TEXTS[lang])).toBeVisible();
    await advance(3_999);
    expectReads(1);
    await advance(1);
    expectReads(2);
    expect(screen.queryByText(BUSY_TEXTS[lang])).toBeNull();
    expect(screen.getByRole("button", { name: text.add })).toBeVisible();
    await advance(60_000);
    expectReads(2);
  });

  it("stops if it is still busy, and leaves the button", async () => {
    vi.mocked(listSlots).mockRejectedValue(busy());
    await open(lang);
    await advance(2_000);
    expectReads(2);
    await advance(120_000);
    expectReads(2);
    expect(screen.getByText(BUSY_TEXTS[lang])).toBeVisible();

    // Asking again is a new attempt, with its own automatic one.
    await click(text.retry);
    expectReads(3);
    await advance(2_000);
    expectReads(4);
    await advance(120_000);
    expectReads(4);
  });
});

describe("a busy read", () => {
  it("waits for a short default delay without Retry-After", async () => {
    vi.mocked(listSlots).mockRejectedValueOnce(busy(null));
    await open();
    await advance(DEFAULT_BUSY_DELAY_MS - 1);
    expectReads(1);
    await advance(1);
    expectReads(2);
  });

  it("is not done twice when the button is used first", async () => {
    vi.mocked(listSlots).mockRejectedValueOnce(busy());
    await open();
    await advance(500);
    await click("Réessayer");
    expectReads(2);
    await advance(60_000);
    expectReads(2);
  });

  it("is not done again for another failure", async () => {
    vi.mocked(listSlots).mockRejectedValueOnce(new ApiError(503, null, "Down"));
    await open();
    await advance(60_000);
    expectReads(1);
  });

  it("is not done again after leaving the page", async () => {
    vi.mocked(listSlots).mockRejectedValueOnce(busy());
    await open();
    cleanup();
    await advance(60_000);
    expectReads(1);
  });

  it("waits for the page to be visible, then for the time left", async () => {
    vi.mocked(listSlots).mockRejectedValueOnce(busy());
    await open();
    await advance(500);
    await setVisibility("hidden");
    await advance(60_000);
    expectReads(1);
    await setVisibility("visible");
    await advance(1_499);
    expectReads(1);
    await advance(1);
    expectReads(2);
    await advance(60_000);
    expectReads(2);
  });
});

describe.each(["fr", "en"] as const)("a busy action (%s)", (lang) => {
  it("is never repeated, and is followed by a single delayed read", async () => {
    vi.mocked(createService).mockRejectedValue(busy(3));
    await open(lang);
    vi.mocked(listSlots).mockRejectedValue(busy());
    await addService(lang);
    expect(screen.getByText(BUSY_ACTION_TEXTS[lang].create)).toBeVisible();
    await advance(2_999);
    expectReads(1);
    expect(refreshSession).not.toHaveBeenCalled();
    await advance(1);
    expectReads(2);
    expect(refreshSession).toHaveBeenCalledTimes(1);

    // That read was busy too: its plain message, and nothing more by itself.
    expect(screen.getByText(BUSY_TEXTS[lang])).toBeVisible();
    expect(screen.getByText(BUSY_ACTION_TEXTS[lang].create)).toBeVisible();
    await advance(120_000);
    expectReads(2);
    expect(createService).toHaveBeenCalledTimes(1);
  });
});

describe.each(["fr", "en"] as const)("the refresh notice (%s)", (lang) => {
  const text = TEXTS[lang];
  const notice = () => screen.queryByText(text.refreshingList);

  it("is shown until the delayed read has answered", async () => {
    vi.mocked(createService).mockRejectedValue(busy(3));
    await open(lang);
    expect(notice()).toBeNull();
    await addService(lang);
    expect(notice()).toBeVisible();
    expect(notice()!.closest("[role=status]")).not.toBeNull();
    let answer: (slots: SlotDto[]) => void = () => {};
    vi.mocked(listSlots).mockReturnValueOnce(
      new Promise((resolve) => (answer = resolve)),
    );
    await advance(3_000);
    expectReads(2);
    // The lists on screen are still the old ones.
    expect(notice()).toBeVisible();
    await act(async () => answer([]));
    expect(notice()).toBeNull();
  });

  it("goes away when the delayed read fails", async () => {
    vi.mocked(createService).mockRejectedValue(busy());
    await open(lang);
    await addService(lang);
    expect(notice()).toBeVisible();
    vi.mocked(listSlots).mockRejectedValue(busy());
    await advance(2_000);
    expect(screen.getByText(BUSY_TEXTS[lang])).toBeVisible();
    expect(notice()).toBeNull();
  });

  it("is also shown in an open drawer on a phone", async () => {
    vi.stubGlobal("matchMedia", () =>
      Object.assign(new EventTarget(), { matches: false }),
    );
    try {
      vi.mocked(createService).mockRejectedValue(busy());
      await open(lang);
      await addService(lang);
      await act(async () => visit("/dashboard"));
      await click(text.addSlot);
      const drawer = within(screen.getByRole("dialog"));
      const inside = drawer.getByText(text.refreshingList);
      expect(inside).toBeVisible();
      expect(inside.closest("[role=status]")).not.toBeNull();
      await advance(2_000);
      expectReads(2);
      expect(drawer.queryByText(text.refreshingList)).toBeNull();
    } finally {
      vi.unstubAllGlobals();
    }
  });

  it("gives way to the error in an open drawer, with a retry", async () => {
    vi.stubGlobal("matchMedia", () =>
      Object.assign(new EventTarget(), { matches: false }),
    );
    try {
      vi.mocked(createService).mockRejectedValue(busy());
      await open(lang);
      await addService(lang);
      await act(async () => visit("/dashboard"));
      await click(text.addSlot);
      const drawer = within(screen.getByRole("dialog"));
      const retry = () =>
        act(async () =>
          fireEvent.click(drawer.getByRole("button", { name: text.retry })),
        );
      expect(drawer.queryByRole("button", { name: text.retry })).toBeNull();

      vi.mocked(listSlots).mockRejectedValueOnce(busy());
      await advance(2_000);
      expectReads(2);
      const error = drawer.getByText(BUSY_TEXTS[lang]);
      expect(error).toBeVisible();
      expect(error.closest("[role=alert]")).not.toBeNull();
      expect(drawer.queryByText(text.refreshingList)).toBeNull();

      let fail: (error: ApiError) => void = () => {};
      vi.mocked(listSlots).mockReturnValueOnce(
        new Promise((_, reject) => (fail = reject)),
      );
      drawer.getByRole("button", { name: text.retry }).focus();
      await retry();
      expectReads(3);
      // The button is gone: the drawer tells why, and keeps the focus.
      expect(drawer.getByText(text.refreshingList)).toBeVisible();
      expect(drawer.queryByText(BUSY_TEXTS[lang])).toBeNull();
      expect(screen.getByRole("dialog")).toHaveFocus();
      await act(async () => fail(new ApiError(500, null, "Oops")));
      expect(drawer.getByText(text.refreshFailed)).toBeVisible();

      await retry();
      expectReads(4);
      expect(drawer.queryByText(text.refreshFailed)).toBeNull();
      expect(drawer.queryByText(text.refreshingList)).toBeNull();
      expect(drawer.queryByRole("button", { name: text.retry })).toBeNull();
    } finally {
      vi.unstubAllGlobals();
    }
  });
});

it("does not show the refresh notice for a plain refresh by hand", async () => {
  await open();
  vi.mocked(listSlots).mockReturnValueOnce(new Promise(() => {}));
  await click("Actualiser");
  expect(screen.getByRole("button", { name: "Actualisation…" })).toBeVisible();
  expect(screen.queryByText(TEXTS.fr.refreshingList)).toBeNull();
});

describe("a busy action", () => {
  beforeEach(() => {
    vi.mocked(createService).mockRejectedValue(busy());
  });

  it("keeps a single timer when it fails twice", async () => {
    await open();
    await addService();
    await advance(1_500);
    await addService();
    expect(createService).toHaveBeenCalledTimes(2);
    await advance(1_999);
    expectReads(1);
    await advance(1);
    expectReads(2);
    await advance(60_000);
    expectReads(2);
  });

  it("does not wait less when a later failure asks for a shorter delay", async () => {
    vi.mocked(createService)
      .mockRejectedValueOnce(busy(10))
      .mockRejectedValueOnce(busy(2));
    await open();
    await addService();
    await advance(1_000);
    await addService();
    expect(createService).toHaveBeenCalledTimes(2);
    // 9,999 ms after the first failure.
    await advance(8_999);
    expectReads(1);
    // Nor more: the second failure does not start the 10 s again.
    await advance(1);
    expectReads(2);
    await advance(60_000);
    expectReads(2);
  });

  it.each([
    ["succeeds", null, null],
    ["is busy", busy(), BUSY_TEXTS.fr],
    ["fails", new ApiError(500, null, "Oops"), TEXTS.fr.refreshFailed],
  ])(
    "keeps the longest delay and the subscription alert when the delayed read %s",
    async (_, readError, readText) => {
      const alert = () => screen.queryByText(/^Un abonnement actif est requis/);
      const unconfirmed = () =>
        screen.queryByText(/^Nous n'avons pas pu confirmer l'ajout/);
      vi.mocked(createService)
        .mockRejectedValueOnce(busy(10))
        .mockRejectedValueOnce(busy(2))
        .mockRejectedValueOnce(new ApiError(402, "SUBSCRIPTION_REQUIRED", "No"))
        .mockRejectedValueOnce(new ApiError(500, null, "Oops"));
      await open();
      await addService();
      await advance(1_000);
      await addService();
      await advance(1_000);
      await addService();
      expect(alert()).toBeVisible();
      // At 3.2 s, the second answer has expired, but not the first one.
      await advance(1_200);
      await addService();
      expect(createService).toHaveBeenCalledTimes(4);
      expect(unconfirmed()).toBeVisible();
      expect(alert()).toBeVisible();

      if (readError) vi.mocked(listSlots).mockRejectedValueOnce(readError);
      await advance(6_799);
      expectReads(1);
      expect(screen.getByText(TEXTS.fr.refreshingList)).toBeVisible();
      await advance(1);
      expectReads(2);
      expect(screen.queryByText(TEXTS.fr.refreshingList)).toBeNull();
      expect(alert()).toBeVisible();
      for (const text of [BUSY_TEXTS.fr, TEXTS.fr.refreshFailed]) {
        if (text === readText) expect(screen.getByText(text)).toBeVisible();
        else expect(screen.queryByText(text)).toBeNull();
      }
      // The lists do not tell by themselves whether the action went through.
      expect(unconfirmed()).toBeVisible();
      await advance(60_000);
      expectReads(2);
      expect(createService).toHaveBeenCalledTimes(4);
    },
  );

  it("keeps the subscription alert when an uncertain failure refreshes at once", async () => {
    const alert = () => screen.queryByText(/^Un abonnement actif est requis/);
    vi.mocked(createService)
      .mockRejectedValueOnce(new ApiError(402, "SUBSCRIPTION_REQUIRED", "No"))
      .mockRejectedValueOnce(new ApiError(500, null, "Oops"));
    await open();
    await addService();
    expect(alert()).toBeVisible();
    await addService();
    expectReads(2);
    expect(alert()).toBeVisible();
  });

  it("keeps the subscription alert hidden by a drawer when retrying in it", async () => {
    const alert = () => screen.queryByText(/^Un abonnement actif est requis/);
    vi.stubGlobal("matchMedia", () =>
      Object.assign(new EventTarget(), { matches: false }),
    );
    try {
      vi.mocked(createService)
        .mockRejectedValueOnce(new ApiError(402, "SUBSCRIPTION_REQUIRED", "No"))
        .mockRejectedValueOnce(new ApiError(500, null, "Oops"));
      await open();
      await addService();
      vi.mocked(listSlots).mockRejectedValueOnce(new ApiError(500, null, "Oops"));
      await addService();
      expectReads(2);
      await act(async () => visit("/dashboard"));
      await click(TEXTS.fr.addSlot);
      const drawer = within(screen.getByRole("dialog"));
      expect(drawer.getByText(TEXTS.fr.refreshFailed)).toBeVisible();
      expect(alert()).toBeVisible();

      await act(async () =>
        fireEvent.click(drawer.getByRole("button", { name: TEXTS.fr.retry })),
      );
      expectReads(3);
      expect(drawer.queryByText(TEXTS.fr.refreshFailed)).toBeNull();
      expect(alert()).toBeVisible();
    } finally {
      vi.unstubAllGlobals();
    }
  });

  it("keeps a subscription alert that arrived during the wait", async () => {
    const alert = () => screen.queryByText(/^Un abonnement actif est requis/);
    await open();
    await addService();
    vi.mocked(createService).mockRejectedValue(
      new ApiError(402, "SUBSCRIPTION_REQUIRED", "No"),
    );
    await advance(500);
    await addService();
    expect(alert()).toBeVisible();
    await advance(1_500);
    expectReads(2);
    expect(alert()).toBeVisible();
    // Refreshing by hand still clears it.
    await click("Actualiser");
    expectReads(3);
    expect(alert()).toBeNull();
  });

  it("is followed by no other read when refreshing by hand", async () => {
    await open();
    await addService();
    await advance(500);
    await click("Actualiser");
    expectReads(2);
    await advance(60_000);
    expectReads(2);
  });

  it("still shows its outcome when the page was hidden", async () => {
    await open();
    await addService();
    await setVisibility("hidden");
    await advance(60_000);
    expectReads(1);
    await setVisibility("visible");
    await advance(1_999);
    expectReads(1);
    await advance(1);
    expectReads(2);
  });

  it("makes an uncertain failure wait for the same delay", async () => {
    await open();
    await addService();
    vi.mocked(createService).mockRejectedValue(new ApiError(500, null, "Oops"));
    await advance(500);
    await addService();
    expectReads(1);
    await advance(2_000);
    expectReads(2);
    await advance(60_000);
    expectReads(2);
    // Without a busy answer, the lists are read at once, as before.
    await addService();
    expectReads(3);
  });

  it("holds the polling until the delayed read", async () => {
    vi.mocked(createService).mockRejectedValue(busy(30));
    vi.mocked(listSlots).mockResolvedValue([OPEN_SLOT]);
    // The offers of the slot are open too, as on desktop.
    vi.stubGlobal("matchMedia", () =>
      Object.assign(new EventTarget(), { matches: true }),
    );
    try {
      await open();
      await addService();
      vi.mocked(listSlots).mockClear();
      vi.mocked(listSlotOffers).mockClear();
      await advance(29_000);
      await setVisibility("hidden");
      await setVisibility("visible");
      expect(listSlots).not.toHaveBeenCalled();
      expect(listSlotOffers).not.toHaveBeenCalled();
      await advance(1_000);
      expect(listSlots).toHaveBeenCalledTimes(1);
      expect(listSlotOffers).toHaveBeenCalledTimes(1);
      await advance(OFFER_POLL_MS);
      expect(listSlots).toHaveBeenCalledTimes(2);
      expect(listSlotOffers).toHaveBeenCalledTimes(2);
    } finally {
      vi.unstubAllGlobals();
    }
  });
});

it("polls again no earlier than a busy poll allows", async () => {
  vi.mocked(listSlots).mockResolvedValue([OPEN_SLOT]);
  await open();
  vi.mocked(listSlots).mockClear();
  vi.mocked(listSlots).mockRejectedValueOnce(busy(30));
  await advance(OFFER_POLL_MS);
  expect(listSlots).toHaveBeenCalledTimes(1);
  await advance(OFFER_POLL_MS * 2);
  expect(listSlots).toHaveBeenCalledTimes(1);
  await advance(OFFER_POLL_MS);
  expect(listSlots).toHaveBeenCalledTimes(2);
  expect(screen.queryByText(BUSY_TEXTS.fr)).toBeNull();
});

const limited = (retryAfterSeconds: number | null = null) =>
  new ApiError(429, "RATE_LIMITED", "Slow down", { retryAfterSeconds });

describe("a rate-limited read", () => {
  it("is done again once, after 30 seconds without Retry-After", async () => {
    vi.mocked(listSlots).mockRejectedValueOnce(limited());
    await open();
    await advance(DEFAULT_RATE_LIMIT_DELAY_MS - 1);
    expectReads(1);
    await advance(1);
    expectReads(2);
    await advance(120_000);
    expectReads(2);
  });

  it("waits for the Retry-After it gives", async () => {
    vi.mocked(listSlots).mockRejectedValueOnce(limited(5));
    await open();
    await advance(4_999);
    expectReads(1);
    await advance(1);
    expectReads(2);
  });

  it("holds the polling of the lists until then", async () => {
    vi.mocked(listSlots).mockResolvedValue([OPEN_SLOT]);
    await open();
    const reads = vi.mocked(listSlots).mock.calls.length;
    vi.mocked(listSlots).mockRejectedValueOnce(limited());
    await advance(OFFER_POLL_MS);
    expect(listSlots).toHaveBeenCalledTimes(reads + 1);
    await advance(OFFER_POLL_MS);
    // Still inside the 30 seconds: no new poll.
    expect(listSlots).toHaveBeenCalledTimes(reads + 1);
    await advance(DEFAULT_RATE_LIMIT_DELAY_MS);
    expect(vi.mocked(listSlots).mock.calls.length).toBeGreaterThan(reads + 1);
  });

  it("holds the polling of the offers after its first read was rate limited", async () => {
    vi.mocked(listSlots).mockResolvedValue([OPEN_SLOT]);
    vi.mocked(listSlotOffers).mockRejectedValue(limited());
    vi.stubGlobal(
      "matchMedia",
      () => Object.assign(new EventTarget(), { matches: true }),
    );
    try {
      await open("fr", "/dashboard");
      await click(/^Voir les offres/);
      const offers = () => vi.mocked(listSlotOffers).mock.calls.length;
      const first = offers();
      expect(first).toBeGreaterThan(0);
      // Still inside the 30 seconds: no new read.
      await advance(DEFAULT_RATE_LIMIT_DELAY_MS - 1);
      expect(offers()).toBe(first);
      await advance(OFFER_POLL_MS + 1);
      expect(offers()).toBeGreaterThan(first);
    } finally {
      vi.unstubAllGlobals();
    }
  });

  it("holds the polling of the offers until then", async () => {
    vi.mocked(listSlots).mockResolvedValue([OPEN_SLOT]);
    vi.stubGlobal(
      "matchMedia",
      () => Object.assign(new EventTarget(), { matches: true }),
    );
    try {
      await open("fr", "/dashboard");
      await click(/^Voir les offres/);
      const offers = () => vi.mocked(listSlotOffers).mock.calls.length;
      expect(offers()).toBeGreaterThan(0);
      vi.mocked(listSlotOffers).mockRejectedValueOnce(limited());
      await advance(OFFER_POLL_MS);
      const held = offers();
      await advance(OFFER_POLL_MS);
      expect(offers()).toBe(held);
      await advance(DEFAULT_RATE_LIMIT_DELAY_MS);
      expect(offers()).toBeGreaterThan(held);
    } finally {
      vi.unstubAllGlobals();
    }
  });
});

describe("a rate-limited action", () => {
  it("is never repeated, and the lists are read again after 30 seconds", async () => {
    vi.mocked(createService).mockRejectedValue(limited());
    await open();
    await addService();
    expect(createService).toHaveBeenCalledTimes(1);
    await advance(DEFAULT_RATE_LIMIT_DELAY_MS - 1);
    expectReads(1);
    await advance(1);
    expectReads(2);
    expect(createService).toHaveBeenCalledTimes(1);
    await advance(120_000);
    expect(createService).toHaveBeenCalledTimes(1);
  });
});
