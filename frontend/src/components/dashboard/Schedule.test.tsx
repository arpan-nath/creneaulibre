import { act, cleanup, fireEvent, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import DashboardLayout from "@/app/(site)/dashboard/layout";
import DashboardPage from "@/app/(site)/dashboard/page";
import type { Lang } from "@/i18n/dictionaries";
import {
  ApiError,
  cancelSlot,
  createSlot,
  getBilling,
  getCancelPreview,
  getServices,
  getSlotDeliveries,
  listSlotOffers,
  listSlots,
  listWaitlist,
} from "@/lib/api";
import { expireSession, refreshSession, useSession } from "@/lib/session";
import { OFFER_POLL_MS } from "@/lib/useOfferPolling";
import { visit } from "@/test/navigation";
import { renderInLanguage } from "@/test/renderInLanguage";
import type {
  CancelPreviewRecipientDto,
  OfferStatus,
  SlotDto,
  SlotOfferDto,
  SlotStatus,
} from "@/types/api";

vi.mock("next/navigation", () => import("@/test/navigation"));
vi.mock("next/link", () => import("@/test/navigation"));
vi.mock("@/lib/session", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/session")>()),
  useSession: vi.fn(),
  refreshSession: vi.fn(async () => {}),
  expireSession: vi.fn(),
}));
vi.mock("@/lib/api", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/api")>()),
  cancelSlot: vi.fn(),
  createSlot: vi.fn(),
  getBilling: vi.fn(),
  getCancelPreview: vi.fn(),
  getServices: vi.fn(),
  getSlotDeliveries: vi.fn(),
  listSlotOffers: vi.fn(),
  listSlots: vi.fn(),
  listWaitlist: vi.fn(),
}));

/** Tuesday, December 29, 2026, 10:15 in Toronto. */
const NOW = new Date("2026-12-29T15:15:00Z");

let slots: SlotDto[];
let offers: SlotOfferDto[];
let visibility: DocumentVisibilityState;
/** The `lg` media query. */
let media: EventTarget & { matches: boolean };

/** `time` is in Toronto, in winter: "2026-12-29T09:00". */
function slot(
  id: number,
  time: string,
  status: SlotStatus = "BOOKED",
  practitionerName = "Dre Lavoie",
): SlotDto {
  const start = Date.parse(`${time}:00-05:00`);
  return {
    id,
    clinicId: 1,
    serviceId: 1,
    practitionerName,
    startsAt: new Date(start).toISOString(),
    endsAt: new Date(start + 30 * 60_000).toISOString(),
    status,
  };
}

function offer(id: number, status: OfferStatus = "PENDING"): SlotOfferDto {
  return {
    id,
    slotId: 1,
    waitlistEntryId: id,
    patientName: `Patient ${id}`,
    notifyChannel: "BOTH",
    token: `token-${id}`,
    claimUrl: `http://localhost:3000/claim/token-${id}`,
    status,
    sentAt: NOW.toISOString(),
    expiresAt: new Date(NOW.getTime() + 30 * 60_000).toISOString(),
    claimedAt: null,
  };
}

beforeEach(() => {
  vi.clearAllMocks();
  vi.useFakeTimers({ now: NOW, shouldAdvanceTime: true });
  slots = [];
  offers = [];
  visibility = "visible";
  vi.spyOn(document, "visibilityState", "get").mockImplementation(
    () => visibility,
  );
  media = Object.assign(new EventTarget(), { matches: true });
  vi.stubGlobal("matchMedia", () => media);
  vi.mocked(useSession).mockReturnValue({
    status: "authenticated",
    epoch: 1,
    session: {
      clinicId: 1,
      clinicSlug: "clinique-test",
      clinicName: "Clinique Test",
      email: "test@example.com",
      role: "STAFF",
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
  vi.mocked(getServices).mockResolvedValue([
    { id: 1, clinicId: 1, name: "Nettoyage", durationMinutes: 45 },
    { id: 2, clinicId: 1, name: "Urgence", durationMinutes: 30 },
  ]);
  vi.mocked(listSlots).mockImplementation(async () => slots);
  vi.mocked(listSlotOffers).mockImplementation(async () => offers);
  vi.mocked(listWaitlist).mockResolvedValue([]);
});

afterEach(() => {
  cleanup();
  vi.useRealTimers();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
  document.body.style.overflow = "";
});

const user = userEvent.setup({ advanceTimers: (ms) => vi.advanceTimersByTime(ms) });

async function renderSchedule(lang: Lang = "fr") {
  visit("/dashboard");
  renderInLanguage(
    lang,
    <DashboardLayout>
      <DashboardPage />
    </DashboardLayout>,
  );
  await screen.findByRole("group", {
    name: lang === "fr" ? "Choisir un jour" : "Choose a day",
  });
}

const click = (name: string | RegExp) =>
  user.click(screen.getByRole("button", { name }));
const days = () =>
  within(
    screen.getByRole("group", { name: "Choisir un jour" }),
  ).getAllByRole("button");
const dayTitle = () => document.getElementById("schedule-day")!.textContent;
const rowTimes = () =>
  screen
    .queryAllByRole("listitem")
    // A row starts with its time.
    .flatMap((row) => /^\d+\sh\s\d\d/.exec(row.textContent ?? "") ?? [])
    .map((time) => time.replace(/\s/g, " "));
const advance = (ms: number) =>
  act(() => vi.advanceTimersByTimeAsync(ms));
const setVisibility = (next: DocumentVisibilityState) =>
  act(async () => {
    visibility = next;
    document.dispatchEvent(new Event("visibilitychange"));
  });

describe("week picker", () => {
  it("goes from Monday to Sunday, with counts and offers", async () => {
    slots = [
      slot(1, "2026-12-29T09:00"),
      slot(2, "2026-12-29T11:00"),
      slot(3, "2026-12-30T09:00", "OPEN"),
      // Still Sunday in Toronto, although it is Monday in UTC.
      slot(4, "2027-01-03T20:00"),
    ];
    await renderSchedule();
    expect(days().map((day) => day.getAttribute("aria-label"))).toEqual([
      "Lundi 28 décembre, aucun créneau",
      "Mardi 29 décembre, 2 créneaux",
      "Mercredi 30 décembre, 1 créneau, en offre",
      "Jeudi 31 décembre, aucun créneau",
      "Vendredi 1 janvier, aucun créneau",
      "Samedi 2 janvier, aucun créneau",
      "Dimanche 3 janvier, 1 créneau",
    ]);
    expect(days()[1]).toHaveAttribute("aria-pressed", "true");
    expect(days()[1]).toHaveAttribute("aria-current", "date");
  });

  it.each([
    ["fr", "Choisir un jour", "1 rdv", "3 rdv"],
    ["en", "Choose a day", "1 appt", "3 appts"],
  ] as const)("shows a short count (%s)", async (lang, name, one, many) => {
    slots = [
      slot(1, "2026-12-29T09:00"),
      ...[9, 10, 11].map((hour) =>
        slot(hour, `2026-12-30T${String(hour).padStart(2, "0")}:00`),
      ),
    ];
    await renderSchedule(lang);
    const picker = within(screen.getByRole("group", { name }));
    expect(picker.getByText(one)).toBeVisible();
    expect(picker.getByText(many)).toBeVisible();
  });

  it.each([
    ["today when it has a slot, even past", ["2026-12-29T08:00", "2026-12-30T09:00"], "Mardi 29 décembre"],
    ["the first upcoming day with a slot", ["2026-12-28T09:00", "2027-01-06T09:00", "2026-12-31T09:00"], "Jeudi 31 décembre"],
    ["today when every slot is past", ["2026-12-21T09:00", "2026-12-28T09:00"], "Mardi 29 décembre"],
    ["today without any slot", [], "Mardi 29 décembre"],
  ])("starts on %s", async (_, times, title) => {
    slots = times.map((time, id) => slot(id, time));
    await renderSchedule();
    expect(dayTitle()).toBe(title);
  });

  it("moves by weeks, back to the past and to today", async () => {
    slots = [slot(1, "2026-12-22T09:00"), slot(2, "2026-12-29T09:00")];
    await renderSchedule();
    await click("Semaine précédente");
    expect(dayTitle()).toBe("Mardi 22 décembre");
    expect(rowTimes()).toEqual(["9 h 00"]);
    await click("Aujourd'hui");
    expect(dayTitle()).toBe("Mardi 29 décembre");
    await click("Semaine suivante");
    expect(dayTitle()).toBe("Mardi 5 janvier 2027");
  });

  it("keeps the chosen day when the lists are read again", async () => {
    slots = [slot(1, "2026-12-31T09:00")];
    await renderSchedule();
    await click(/^Lundi 28/);
    slots = [...slots, slot(2, "2026-12-29T09:00")];
    await click("Actualiser");
    expect(await screen.findByRole("button", { name: /^Mardi 29.*1 créneau/ })).toBeVisible();
    expect(dayTitle()).toBe("Lundi 28 décembre");
  });

  it("sorts by start, and filters by practitioner", async () => {
    slots = [
      slot(1, "2026-12-29T14:00", "BOOKED", "Dr Roy"),
      slot(2, "2026-12-29T09:00"),
      slot(3, "2026-12-29T11:00", "BOOKED", " dre  lavoie "),
      slot(4, "2026-12-30T09:00"),
    ];
    await renderSchedule();
    expect(rowTimes()).toEqual(["9 h 00", "11 h 00", "14 h 00"]);
    const filter = screen.getByRole("group", { name: "Filtrer par praticien" });
    expect(
      within(filter)
        .getAllByRole("button")
        .map((pill) => pill.textContent),
    ).toEqual(["Tous", "Dr Roy", "Dre Lavoie"]);

    await click("Dre Lavoie");
    expect(rowTimes()).toEqual(["9 h 00", "11 h 00"]);
    await click("Dr Roy");
    await click(/^Mercredi 30/);
    expect(
      screen.getByText("Aucun créneau pour Dr Roy ce jour-là."),
    ).toBeVisible();
    await click("Voir tous les praticiens");
    expect(rowTimes()).toEqual(["9 h 00"]);
  });
});

describe("active offer", () => {
  beforeEach(() => {
    slots = [slot(1, "2026-12-29T14:00", "OPEN"), slot(2, "2026-12-29T15:00")];
    offers = [offer(1), offer(2, "EXPIRED")];
  });

  it("opens by itself on desktop, with its countdown and its links", async () => {
    await renderSchedule();
    const panel = await screen.findByRole("region", { name: "Offre en cours" });
    expect(await within(panel).findByText("Patient 1")).toBeVisible();
    expect(within(panel).getByRole("timer")).toHaveTextContent(
      /(30|29)\smin.*temps restant/,
    );
    expect(within(panel).getAllByText("SMS + Courriel")).toHaveLength(2);
    // Only the pending offer has a link worth sharing.
    const copy = within(panel).getAllByRole("button", { name: /^Copier le lien/ });
    expect(copy).toHaveLength(1);
    await user.click(copy[0]);
    expect(await within(panel).findByText("Copié !")).toBeVisible();
    await expect(navigator.clipboard.readText()).resolves.toBe(
      "http://localhost:3000/claim/token-1",
    );
    expect(screen.queryByRole("button", { name: /Actualiser les offres/ })).toBeNull();
    // Opening by itself does not steal the focus.
    expect(panel).not.toHaveFocus();
  });

  it("does not open a drawer by itself on a phone", async () => {
    media.matches = false;
    await renderSchedule();
    expect(screen.queryByRole("dialog")).toBeNull();
    expect(document.body.style.overflow).toBe("");
  });

  it.each([
    ["Escape", () => user.keyboard("{Escape}")],
    ["the backdrop", () => user.click(screen.getByTestId("panel-backdrop"))],
    ["its button", () => click("Fermer")],
  ])("is a drawer on a phone, closed by %s", async (_, close) => {
    media.matches = false;
    await renderSchedule();
    const trigger = screen.getByRole("button", { name: /^Voir les offres/ });
    await user.click(trigger);
    expect(screen.getByRole("dialog", { name: "Offre en cours" })).toHaveFocus();
    expect(document.body.style.overflow).toBe("hidden");
    await close();
    expect(screen.queryByRole("dialog")).toBeNull();
    expect(document.body.style.overflow).toBe("");
    expect(trigger).toHaveFocus();
  });

  it("releases the page scroll when its view is left or unmounted", async () => {
    media.matches = false;
    await renderSchedule();
    await click(/^Voir les offres/);
    visit("/dashboard?tab=waitlist");
    expect(document.body.style.overflow).toBe("");
    visit("/dashboard");
    expect(document.body.style.overflow).toBe("hidden");
    cleanup();
    expect(document.body.style.overflow).toBe("");
  });

  it("polls while visible, and stops once the slot is taken", async () => {
    await renderSchedule();
    await screen.findByText("Patient 1");
    const reads = vi.mocked(listSlots).mock.calls.length;
    const offerReads = vi.mocked(listSlotOffers).mock.calls.length;
    await advance(OFFER_POLL_MS);
    expect(listSlots).toHaveBeenCalledTimes(reads + 1);
    expect(listSlotOffers).toHaveBeenCalledTimes(offerReads + 1);

    slots = [slot(1, "2026-12-29T14:00", "CLAIMED"), slots[1]];
    offers = [offer(1, "CLAIMED"), offer(2, "EXPIRED")];
    await advance(OFFER_POLL_MS);
    // The panel stays, to show who got the slot.
    const panel = screen.getByRole("region", { name: "Offres de ce créneau" });
    expect(within(panel).getByText("Créneau obtenu")).toBeVisible();
    expect(within(panel).queryByRole("timer")).toBeNull();

    vi.mocked(listSlots).mockClear();
    vi.mocked(listSlotOffers).mockClear();
    await advance(OFFER_POLL_MS * 3);
    expect(listSlots).not.toHaveBeenCalled();
    expect(listSlotOffers).not.toHaveBeenCalled();
  });

  it("pauses while hidden, aborting its read, and resumes at once", async () => {
    await renderSchedule();
    await screen.findByText("Patient 1");
    vi.mocked(listSlots).mockClear();
    vi.mocked(listSlots).mockReturnValueOnce(new Promise(() => {}));
    await advance(OFFER_POLL_MS);
    const signal = vi.mocked(listSlots).mock.calls[0][2]!;
    // A slow read is not restarted at every tick.
    await advance(OFFER_POLL_MS);
    expect(listSlots).toHaveBeenCalledTimes(1);
    expect(signal.aborted).toBe(false);

    await setVisibility("hidden");
    expect(signal.aborted).toBe(true);
    await advance(OFFER_POLL_MS * 3);
    expect(listSlots).toHaveBeenCalledTimes(1);

    await setVisibility("visible");
    expect(listSlots).toHaveBeenCalledTimes(2);
    await advance(OFFER_POLL_MS);
    expect(listSlots).toHaveBeenCalledTimes(3);

    cleanup();
    await advance(OFFER_POLL_MS * 2);
    expect(listSlots).toHaveBeenCalledTimes(3);
  });

  it("stays silent when a poll fails, except for an expired session", async () => {
    await renderSchedule();
    await screen.findByText("Patient 1");
    vi.mocked(listSlots).mockRejectedValueOnce(new ApiError(0, null, "Down"));
    vi.mocked(listSlotOffers).mockRejectedValueOnce(new ApiError(0, null, "Down"));
    await advance(OFFER_POLL_MS);
    expect(screen.getByText("Patient 1")).toBeVisible();
    expect(screen.queryByText(/a échoué|Impossible/)).toBeNull();
    expect(expireSession).not.toHaveBeenCalled();
    vi.mocked(listSlots).mockRejectedValueOnce(new ApiError(401, null, "Out"));
    await advance(OFFER_POLL_MS);
    expect(expireSession).toHaveBeenCalledWith(1);
  });

  it.each([401, 403])("stops polling after a %i, until a refresh", async (status) => {
    await renderSchedule();
    await screen.findByText("Patient 1");
    vi.mocked(listSlots).mockClear();
    vi.mocked(listSlotOffers).mockClear();
    vi.mocked(listSlots).mockRejectedValueOnce(new ApiError(status, null, "No"));
    vi.mocked(listSlotOffers).mockRejectedValueOnce(new ApiError(status, null, "No"));
    await advance(OFFER_POLL_MS);
    expect(listSlots).toHaveBeenCalledTimes(1);
    expect(listSlotOffers).toHaveBeenCalledTimes(1);
    expect(vi.mocked(expireSession).mock.calls.length > 0).toBe(status === 401);

    await advance(OFFER_POLL_MS * 3);
    await setVisibility("hidden");
    await setVisibility("visible");
    expect(listSlots).toHaveBeenCalledTimes(1);
    expect(listSlotOffers).toHaveBeenCalledTimes(1);
    expect(screen.getByText("Patient 1")).toBeVisible();

    await click("Actualiser");
    // The interval starts again once the lists are read.
    await advance(OFFER_POLL_MS + 1000);
    expect(listSlots).toHaveBeenCalledTimes(3);
    expect(listSlotOffers).toHaveBeenCalledTimes(3);
  });

  it("does not poll offers whose first read got a 403", async () => {
    vi.mocked(listSlotOffers).mockRejectedValue(new ApiError(403, "FORBIDDEN", "No"));
    await renderSchedule();
    expect(await screen.findByText(/pas accès aux données de cet établissement\./)).toBeVisible();
    await advance(OFFER_POLL_MS * 3);
    expect(listSlotOffers).toHaveBeenCalledTimes(1);
  });

  it("keeps the focus and the keys when a focused button of the drawer goes", async () => {
    media.matches = false;
    vi.mocked(listSlotOffers).mockRejectedValueOnce(new ApiError(500, null, "Down"));
    await renderSchedule();
    const trigger = screen.getByRole("button", { name: /^Voir les offres/ });
    await user.click(trigger);
    const retry = await screen.findByRole("button", { name: "Réessayer" });
    await user.click(retry);
    expect(await screen.findByText("Patient 1")).toBeVisible();
    expect(retry).not.toBeInTheDocument();
    const drawer = screen.getByRole("dialog");
    expect(drawer).toHaveFocus();

    // Lost in a way that nothing reports.
    act(() => drawer.blur());
    expect(document.body).toHaveFocus();
    await user.tab();
    expect(screen.getByRole("button", { name: "Fermer" })).toHaveFocus();
    await user.tab({ shift: true });
    expect(drawer).toContainElement(document.activeElement as HTMLElement);

    act(() => (document.activeElement as HTMLElement).blur());
    expect(document.body).toHaveFocus();
    await user.keyboard("{Escape}");
    expect(screen.queryByRole("dialog")).toBeNull();
    expect(trigger).toHaveFocus();
  });

  it("does not close the desktop column with Escape", async () => {
    await renderSchedule();
    await click(/^Voir les offres/);
    await user.keyboard("{Escape}");
    expect(screen.getByRole("region", { name: "Offre en cours" })).toBeVisible();
  });

  it("has a retry button when the offers cannot be read", async () => {
    vi.mocked(listSlotOffers).mockRejectedValueOnce(new ApiError(500, null, "Down"));
    await renderSchedule();
    expect(await screen.findByText(/Impossible de charger les offres/)).toBeVisible();
    await click("Réessayer");
    expect(await screen.findByText("Patient 1")).toBeVisible();
  });
});

it("does not poll without an active offer", async () => {
  slots = [slot(1, "2026-12-29T14:00")];
  await renderSchedule();
  await advance(OFFER_POLL_MS * 3);
  expect(listSlots).toHaveBeenCalledTimes(1);
});

describe("cancellation", () => {
  const CHANNELS = ["SMS", "EMAIL", "BOTH"] as const;
  function preview(count: number) {
    const recipients = Array.from(
      { length: count },
      (_, index): CancelPreviewRecipientDto => ({
        waitlistEntryId: index,
        patientName: `Client ${index}`,
        channel: CHANNELS[index % 3],
      }),
    );
    vi.mocked(getCancelPreview).mockResolvedValue({
      slotId: 1,
      serviceId: 1,
      serviceName: "Nettoyage",
      waveSize: 3,
      totalEligible: count,
      recipients,
    });
  }

  beforeEach(() => {
    slots = [slot(1, "2026-12-29T14:00")];
  });

  it.each([
    ["fr", 0, "Annuler le rendez-vous", /personne ne sera prévenu/],
    ["fr", 1, "Annuler et prévenir 1 personne", /1 personne sera prévenue/],
    ["fr", 4, "Annuler et prévenir 4 personnes", /vagues de 3 au maximum/],
    ["en", 0, "Cancel appointment", /nobody will be notified/],
    ["en", 1, "Cancel and notify 1 person", /1 person will be notified/],
    ["en", 4, "Cancel and notify 4 people", /waves of up to 3/],
  ] as const)("announces who is notified (%s, %i)", async (lang, count, button, text) => {
    preview(count);
    await renderSchedule(lang);
    await click(lang === "fr" ? /^Annuler, Nettoyage/ : /^Cancel, Nettoyage/);
    expect(await screen.findByRole("button", { name: button })).toBeVisible();
    expect(screen.getByText(text)).toBeVisible();
    expect(screen.queryAllByText(/^Client \d$/)).toHaveLength(count);
    if (count === 4) {
      const badges = lang === "fr" ? ["Courriel", "SMS + Courriel"] : ["Email", "SMS + Email"];
      const panel = within(screen.getByRole("region", { name: /Annuler ce|Cancel this/ }));
      for (const badge of badges) expect(panel.getByText(badge)).toBeVisible();
      expect(panel.getAllByText("SMS")).toHaveLength(2);
    }
    expect(getCancelPreview).toHaveBeenCalledWith(1, 1, expect.any(AbortSignal));
    expect(cancelSlot).not.toHaveBeenCalled();
  });

  it("cancels, then shows the offers just sent", async () => {
    preview(1);
    offers = [offer(1)];
    vi.mocked(cancelSlot).mockImplementation(async () => {
      slots = [slot(1, "2026-12-29T14:00", "OPEN")];
      return { slot: slots[0], offersSent: 1 };
    });
    await renderSchedule();
    await click(/^Annuler, /);
    await user.click(
      await screen.findByRole("button", { name: "Annuler et prévenir 1 personne" }),
    );
    expect(cancelSlot).toHaveBeenCalledWith(1, 1);
    const panel = await screen.findByRole("region", { name: "Offre en cours" });
    expect(panel).toHaveFocus();
    expect(panel).toHaveTextContent("1 offre envoyée à la liste d'attente.");
    expect(await within(panel).findByText("Patient 1")).toBeVisible();
    expect(listSlots).toHaveBeenCalledTimes(2);
    expect(listWaitlist).toHaveBeenCalledTimes(2);
  });

  it.each([
    [402, "SUBSCRIPTION_REQUIRED", /exige un abonnement actif/],
    [409, "SLOT_NOT_BOOKED", /ne peut plus être annulé/],
    [401, "UNAUTHORIZED", /session a expiré/],
    [0, null, /confirmer l'annulation/],
  ])("explains a refused cancellation (%i)", async (status, code, text) => {
    preview(1);
    vi.mocked(cancelSlot).mockRejectedValue(new ApiError(status, code, "No"));
    await renderSchedule();
    await click(/^Annuler, /);
    await user.click(
      await screen.findByRole("button", { name: "Annuler et prévenir 1 personne" }),
    );
    const panel = screen.getByRole("region", { name: /^Annuler ce/ });
    expect(await within(panel).findByText(text)).toBeVisible();
    if (status === 401) expect(expireSession).toHaveBeenCalledWith(1);
    if (status === 402) expect(refreshSession).toHaveBeenCalled();
    if (status === 409) expect(listSlots).toHaveBeenCalledTimes(2);
  });

  it.each([
    ["fr", 0, "Réessayer", "Annuler le rendez-vous quand même", /annuler le rendez-vous sans cet aperçu/],
    ["en", 0, "Try again", "Cancel slot anyway", /cancel the slot without this preview/],
    ["en", 403, "Try again", "Cancel slot anyway", /cancel the slot without this preview/],
    ["en", 404, "Try again", "Cancel slot anyway", /cancel the slot without this preview/],
  ] as const)("can cancel without the preview (%s, %i)", async (lang, status, retry, anyway, text) => {
    let fail: (error: ApiError) => void = () => {};
    vi.mocked(getCancelPreview).mockReturnValueOnce(
      new Promise((_, reject) => (fail = reject)),
    );
    vi.mocked(cancelSlot).mockImplementation(async () => {
      slots = [slot(1, "2026-12-29T14:00", "OPEN")];
      return { slot: slots[0], offersSent: 0 };
    });
    await renderSchedule(lang);
    await click(lang === "fr" ? /^Annuler, / : /^Cancel, /);
    // Not while loading.
    expect(screen.queryByRole("button", { name: anyway })).toBeNull();
    await act(async () => fail(new ApiError(status, null, "Down")));
    expect(screen.getByText(text)).toBeVisible();
    expect(screen.getByRole("button", { name: retry })).toBeVisible();
    await click(anyway);
    expect(cancelSlot).toHaveBeenCalledExactlyOnceWith(1, 1);
    expect(
      await screen.findByRole("region", {
        name: lang === "fr" ? "Offre en cours" : "Active offer",
      }),
    ).toBeVisible();
  });

  it("can retry a failed preview, and keep the appointment", async () => {
    vi.mocked(getCancelPreview).mockRejectedValueOnce(new ApiError(0, null, "Down"));
    await renderSchedule();
    await click(/^Annuler, /);
    expect(await screen.findByText(/Impossible de savoir/)).toBeVisible();
    expect(
      screen.getByRole("button", { name: "Annuler le rendez-vous quand même" }),
    ).toBeVisible();
    preview(0);
    await click("Réessayer");
    expect(await screen.findByRole("button", { name: "Annuler le rendez-vous" })).toBeVisible();
    await click("Garder le rendez-vous");
    expect(getCancelPreview).toHaveBeenCalledTimes(2);
    expect(screen.queryByRole("region", { name: /Annuler ce/ })).toBeNull();
    expect(cancelSlot).not.toHaveBeenCalled();
  });
});

describe("new slot", () => {
  const start = () => screen.getByLabelText("Début");
  const end = () => screen.getByLabelText("Fin");
  const type = (field: HTMLElement, value: string) =>
    fireEvent.change(field, { target: { value } });
  const chooseService = (name: string) =>
    user.selectOptions(screen.getByRole("combobox", { name: "Service" }), name);

  beforeEach(() => {
    slots = [
      slot(1, "2026-12-29T14:00", "BOOKED", "Dr Roy"),
      slot(2, "2026-12-30T14:00"),
    ];
  });

  it("is closed until asked for, and follows the day", async () => {
    await renderSchedule();
    expect(screen.queryByLabelText("Début")).toBeNull();
    await click("Ajouter un créneau");
    // 10:15 today: the next full hour.
    expect(start()).toHaveValue("2026-12-29T11:00");
    expect(end()).toHaveValue("");
    await click(/^Mercredi 30/);
    expect(start()).toHaveValue("2026-12-30T09:00");
    type(start(), "2026-12-30T13:00");
    await click(/^Jeudi 31/);
    expect(start()).toHaveValue("2026-12-30T13:00");
  });

  it("computes the end until it is typed, then again on a change", async () => {
    await renderSchedule();
    await click("Ajouter un créneau");
    await chooseService("Nettoyage");
    expect(end()).toHaveValue("2026-12-29T11:45");
    type(start(), "2026-12-29T13:00");
    expect(end()).toHaveValue("2026-12-29T13:45");

    type(end(), "2026-12-29T15:00");
    await user.type(screen.getByLabelText("Praticien"), "Dre Neuve");
    expect(end()).toHaveValue("2026-12-29T15:00");
    await chooseService("Urgence");
    expect(end()).toHaveValue("2026-12-29T13:30");

    type(end(), "2026-12-29T15:00");
    type(start(), "2026-12-29T16:00");
    expect(end()).toHaveValue("2026-12-29T16:30");
    type(end(), "2026-12-29T18:00");
    type(end(), "");
    expect(end()).toHaveValue("2026-12-29T16:30");
  });

  it("picks a known practitioner, or a new one", async () => {
    await renderSchedule();
    await click("Ajouter un créneau");
    const picks = within(
      screen.getByRole("group", { name: "Praticiens de l'établissement" }),
    );
    const roy = picks.getByRole("button", { name: "Dr Roy" });
    await user.click(roy);
    expect(screen.getByLabelText("Praticien")).toHaveValue("Dr Roy");
    expect(roy).toHaveAttribute("aria-pressed", "true");
    await user.type(screen.getByLabelText("Praticien"), "berge");
    expect(roy).toHaveAttribute("aria-pressed", "false");
  });

  it("creates the slot, closes, and shows its day despite the filter", async () => {
    vi.mocked(createSlot).mockImplementation(async (_, body) => ({
      ...body,
      id: 9,
      clinicId: 1,
      status: "BOOKED",
    }));
    await renderSchedule();
    await click("Dr Roy");
    await click("Ajouter un créneau");
    await chooseService("Nettoyage");
    await user.type(screen.getByLabelText("Praticien"), "Dre Neuve");
    type(start(), "2027-01-07T09:00");
    await click("Ajouter le créneau");
    expect(createSlot).toHaveBeenCalledWith(1, {
      serviceId: 1,
      practitionerName: "Dre Neuve",
      startsAt: "2027-01-07T14:00:00Z",
      endsAt: "2027-01-07T14:45:00Z",
    });
    expect(dayTitle()).toBe("Jeudi 7 janvier 2027");
    expect(rowTimes()).toEqual(["9 h 00"]);
    expect(screen.getByText("Le créneau est ajouté.")).toBeVisible();
    expect(screen.queryByLabelText("Début")).toBeNull();
  });

  it("keeps what was typed when the screen is resized", async () => {
    await renderSchedule();
    await click("Ajouter un créneau");
    await user.type(screen.getByLabelText("Praticien"), "Dre Neuve");
    act(() => {
      media.matches = false;
      media.dispatchEvent(new Event("change"));
    });
    expect(screen.getByRole("dialog", { name: "Nouveau créneau" })).toBeVisible();
    expect(document.body.style.overflow).toBe("hidden");
    expect(screen.getByLabelText("Praticien")).toHaveValue("Dre Neuve");
  });
});
