import { act, cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { Lang } from "@/i18n/dictionaries";
import { LanguageProvider } from "@/i18n/LanguageProvider";
import {
  ApiError,
  DEFAULT_BUSY_DELAY_MS,
  getSlotDeliveries,
  listSlotOffers,
} from "@/lib/api";
import { OFFER_POLL_MS } from "@/lib/useOfferPolling";
import { renderInLanguage } from "@/test/renderInLanguage";
import { BUSY_TEXTS, SERVICE_BUSY_BODY } from "@/test/serviceBusy";
import type {
  DeliveryChannel,
  DeliveryItem,
  DeliveryStatus as Status,
  OfferStatus,
  SlotDeliveriesResponse,
  SlotOfferDto,
} from "@/types/api";
import { DeliveryStatus } from "./DeliveryStatus";
import type { MessageKey } from "./shared";
import { SlotOffers } from "./SlotOffers";
import {
  DELIVERY_FAST_PHASE_MS,
  DELIVERY_POLL_LIMIT_MS,
  DELIVERY_MAX_WINDOWS,
  DELIVERY_POLL_MS,
  DELIVERY_SLOW_POLL_MS,
} from "./useSlotDeliveries";

// The clock is stopped: time only passes with advance().
vi.mock("next/navigation", () => import("@/test/navigation"));
vi.mock("next/link", () => import("@/test/navigation"));
vi.mock("@/lib/api", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/api")>()),
  getSlotDeliveries: vi.fn(),
  listSlotOffers: vi.fn(),
}));
// Only read by the details: makes them crash.
const clock = vi.hoisted(() => ({ broken: false }));
vi.mock("@/lib/useNow", async (importOriginal) => {
  const { useNow } = await importOriginal<typeof import("@/lib/useNow")>();
  return {
    useNow: () => {
      if (clock.broken) throw new Error("Broken on purpose");
      return useNow();
    },
  };
});

const NOW = new Date("2026-12-29T15:15:00Z");
const CONSOLE = ["log", "info", "warn", "error", "debug"] as const;

const TEXTS = {
  fr: {
    title: "Suivi des envois",
    loading: "Chargement du suivi des envois…",
    empty: "Aucune notification envoyée pour ce créneau pour l'instant.",
    unavailable: "Le suivi des envois n'est pas disponible pour ce créneau.",
    failed:
      "Impossible de charger le suivi des envois. Vérifiez votre connexion et réessayez.",
    show: "Voir le détail",
    hide: "Masquer le détail",
    emailNote:
      "La réception des courriels ne peut pas être confirmée : ils restent affichés comme envoyés.",
    invalid: "Le suivi des envois a reçu une réponse inattendue. Réessayez.",
    limited: "Trop de tentatives. Veuillez réessayer dans un instant.",
    paused: "Suivi mis en pause",
    refresh: "Actualiser",
    unknown: "Statut inconnu",
    oneUnknown: "1 livré · 1 statut inconnu",
    manyUnknown: "3 statuts inconnus",
    failedHint:
      "Envoi non confirmé. Contactez cette personne par un autre moyen.",
    retry: "Réessayer",
    email: "Courriel",
    now: "à l'instant",
    ago: "il y a 2 minutes",
    status: {
      PENDING: "En attente",
      SENT: "Envoyé",
      DELIVERED: "Livré",
      FAILED: "Échec",
      CANCELLED: "Annulé",
    },
    one: "1 livré · 1 envoyé · 1 en attente · 1 échec · 1 annulé",
    many: "2 livrés · 2 envoyés · 2 en attente · 2 échecs · 2 annulés",
    partial: "4 livrés · 1 en attente · 1 échec",
    emails: "1 livré · 2 envoyés",
    pending: "1 en attente",
    delivered: "1 livré",
  },
  en: {
    title: "Delivery tracking",
    loading: "Loading delivery tracking…",
    empty: "No notification sent for this slot yet.",
    unavailable: "Delivery tracking is not available for this slot.",
    failed:
      "Could not load delivery tracking. Check your connection and try again.",
    show: "Show details",
    hide: "Hide details",
    emailNote: "Email delivery cannot be confirmed: emails stay shown as sent.",
    invalid: "Delivery tracking received an unexpected response. Try again.",
    limited: "Too many attempts. Please try again in a moment.",
    paused: "Tracking paused",
    refresh: "Refresh",
    unknown: "Unknown status",
    oneUnknown: "1 delivered · 1 unknown status",
    manyUnknown: "3 unknown statuses",
    failedHint: "Delivery not confirmed. Contact this person another way.",
    retry: "Try again",
    email: "Email",
    now: "just now",
    ago: "2 minutes ago",
    status: {
      PENDING: "Pending",
      SENT: "Sent",
      DELIVERED: "Delivered",
      FAILED: "Failed",
      CANCELLED: "Cancelled",
    },
    one: "1 delivered · 1 sent · 1 pending · 1 failed · 1 cancelled",
    many: "2 delivered · 2 sent · 2 pending · 2 failed · 2 cancelled",
    partial: "4 delivered · 1 pending · 1 failed",
    emails: "1 delivered · 2 sent",
    pending: "1 pending",
    delivered: "1 delivered",
  },
} as const;


const ALL: Status[] = ["CANCELLED", "FAILED", "PENDING", "SENT", "DELIVERED"];

/** The summary is that of the API, which counts emails as delivered. */
function answer(
  ...deliveries: [DeliveryChannel, Status][]
): SlotDeliveriesResponse {
  const count = (wanted: Status) =>
    deliveries.filter(([, status]) => status === wanted).length;
  return {
    summary: {
      pending: count("PENDING"),
      sent: count("SENT"),
      delivered: count("DELIVERED"),
      failed: count("FAILED"),
    },
    items: deliveries.map(
      ([channel, status], index): DeliveryItem => ({
        id: index + 1,
        channel,
        recipient: {
          displayName: `Patiente Secrète ${index + 1}`,
          maskedContact: channel === "SMS" ? "•••• 4821" : "s•••@exemple.test",
        },
        status,
        updatedAt: NOW.toISOString(),
        ...(status === "FAILED" ? { errorCode: "30003" } : {}),
      }),
    ),
  };
}

const busy = (retryAfterSeconds: number | null = 2) =>
  new ApiError(503, "SERVICE_BUSY", SERVICE_BUSY_BODY.message, {
    retryAfterSeconds,
  });
const limited = (retryAfterSeconds: number | null = null) =>
  new ApiError(429, "RATE_LIMITED", "Slow down", { retryAfterSeconds });
const down = () => new ApiError(500, null, "Down");

/** What the network may send, whatever the contract says. */
const raw = (body: unknown) => body as SlotDeliveriesResponse;
/** The only item of an answer, with other values. */
/** The same answer, with other ids: another wave of notifications. */
const withIds = (response: SlotDeliveriesResponse, ...ids: number[]) =>
  raw({
    ...response,
    items: response.items.map((item, index) => ({
      ...item,
      id: ids[index] ?? item.id,
    })),
  });

const altered = (change: Record<string, unknown>) =>
  raw({ items: [{ ...answer(["SMS", "DELIVERED"]).items[0], ...change }] });

const read = vi.mocked(getSlotDeliveries);
const onError = vi.fn(
  (error: unknown): MessageKey =>
    error instanceof ApiError && error.status === 401
      ? "errorSession"
      : "errorForbidden",
);

let visibility: DocumentVisibilityState;

beforeEach(() => {
  vi.clearAllMocks();
  vi.useFakeTimers({ now: NOW });
  visibility = "visible";
  clock.broken = false;
  vi.spyOn(document, "visibilityState", "get").mockImplementation(
    () => visibility,
  );
  read.mockReset().mockResolvedValue(answer());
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
    await vi.advanceTimersByTimeAsync(0);
  });
const click = (name: string) =>
  act(async () => {
    fireEvent.click(screen.getByRole("button", { name }));
    await vi.advanceTimersByTimeAsync(0);
  });
const expectReads = (times: number) => expect(read).toHaveBeenCalledTimes(times);
const section = (lang: Lang = "fr") =>
  within(screen.getByRole("region", { name: TEXTS[lang].title }));
const summary = (lang?: Lang) => section(lang).getByRole("status");

const view = (version = "1", paused = false) => (
  <DeliveryStatus
    slotId={7}
    version={version}
    paused={paused}
    onError={onError}
  />
);

async function open(lang: Lang = "fr") {
  renderInLanguage(lang, view());
  await advance(0);
}

/** Without the layout, to change the props. */
async function openAlone() {
  localStorage.clear();
  act(() => void window.dispatchEvent(new StorageEvent("storage")));
  const { rerender } = render(view(), { wrapper: LanguageProvider });
  await advance(0);
  return async (version: string, paused = false) => {
    rerender(view(version, paused));
    await advance(0);
  };
}

describe.each(["fr", "en"] as const)("the deliveries of a slot (%s)", (lang) => {
  const text = TEXTS[lang];

  it.each([
    ["one of each", ALL.map((status) => ["SMS", status]), text.one],
    [
      "several of each",
      [...ALL, ...ALL].map((status) => ["SMS", status]),
      text.many,
    ],
    [
      "only what is not zero",
      [
        ["SMS", "FAILED"],
        ["SMS", "PENDING"],
        ...Array.from({ length: 4 }, () => ["SMS", "DELIVERED"]),
      ],
      text.partial,
    ],
    [
      "delivered emails as sent",
      [
        ["EMAIL", "DELIVERED"],
        ["EMAIL", "SENT"],
        ["SMS", "DELIVERED"],
      ],
      text.emails,
    ],
    ["nothing sent", [], text.empty],
  ] as [string, [DeliveryChannel, Status][], string][])(
    "sums up %s",
    async (_, deliveries, expected) => {
      read.mockResolvedValue(answer(...deliveries));
      await open(lang);
      expect(summary(lang).textContent).toBe(expected);
      expect(summary(lang)).toHaveAttribute("aria-live", "polite");
      expect(read).toHaveBeenCalledWith(7, expect.any(AbortSignal));
      if (deliveries.length === 0) {
        expect(screen.queryByRole("button", { name: text.show })).toBeNull();
      }
    },
  );

  it("says that it is loading, until the first answer", async () => {
    read.mockReturnValue(new Promise(() => {}));
    await open(lang);
    expect(summary(lang)).toHaveTextContent(text.loading);
  });

  it("shows and hides the details", async () => {
    read.mockResolvedValue(answer(["SMS", "DELIVERED"]));
    await open(lang);
    const button = screen.getByRole("button", { name: text.show });
    expect(button).toHaveAttribute("aria-expanded", "false");
    const details = document.getElementById(
      button.getAttribute("aria-controls")!,
    );
    expect(details).not.toBeVisible();
    expect(screen.queryByText("Patiente Secrète 1")).toBeNull();

    await click(text.show);
    expect(button).toHaveAttribute("aria-expanded", "true");
    expect(button).toHaveAccessibleName(text.hide);
    expect(details).toBeVisible();
    expect(details).toContainElement(screen.getByText("Patiente Secrète 1"));
    expect(screen.getByText("•••• 4821")).toBeVisible();

    await click(text.hide);
    expect(button).toHaveAttribute("aria-expanded", "false");
    expect(screen.queryByText("Patiente Secrète 1")).toBeNull();
  });

  it.each(
    (["SMS", "EMAIL"] as const).flatMap((channel) =>
      ALL.map((status) => [channel, status] as const),
    ),
  )("shows the channel and the status of an item (%s, %s)", async (channel, status) => {
    read.mockResolvedValue(answer([channel, status]));
    await open(lang);
    await click(text.show);
    const line = section(lang).getByRole("listitem");
    const capped = channel === "EMAIL" && status === "DELIVERED";
    expect(
      within(line).getByText(text.status[capped ? "SENT" : status]),
    ).toBeVisible();
    if (capped) {
      expect(within(line).queryByText(text.status.DELIVERED)).toBeNull();
    }
    expect(
      within(line).getByText(channel === "SMS" ? "SMS" : text.email),
    ).toBeInTheDocument();
    expect(line.querySelector("svg")).toHaveAttribute("aria-hidden", "true");
    expect(screen.queryAllByText(text.emailNote)).toHaveLength(
      channel === "EMAIL" ? 1 : 0,
    );
    expect(screen.queryAllByText(text.failedHint)).toHaveLength(
      status === "FAILED" ? 1 : 0,
    );
    expect(document.documentElement.outerHTML).not.toContain("30003");
  });

  it("tells how long ago, and keeps it up to date", async () => {
    read.mockResolvedValue(answer(["SMS", "DELIVERED"]));
    await open(lang);
    await click(text.show);
    expect(screen.getByText(text.now)).toBeVisible();
    await advance(120_000);
    expect(screen.getByText(text.ago)).toBeVisible();
    expectReads(1);
  });

  it("explains a 404, and does not ask again", async () => {
    read.mockRejectedValue(new ApiError(404, "NOT_FOUND", "No"));
    await open(lang);
    expect(summary(lang)).toHaveTextContent(text.unavailable);
    expect(section(lang).getByRole("alert")).toBeEmptyDOMElement();
    expect(screen.queryByRole("button", { name: text.retry })).toBeNull();
    await advance(DELIVERY_POLL_LIMIT_MS);
    await setVisibility("hidden");
    await setVisibility("visible");
    expectReads(1);
  });

  it("reads again once by itself from a busy API, after its delay", async () => {
    read.mockRejectedValueOnce(busy(4));
    read.mockResolvedValue(answer(["SMS", "DELIVERED"]));
    await open(lang);
    expect(screen.getByText(BUSY_TEXTS[lang])).toBeVisible();
    expect(screen.queryByRole("button", { name: text.retry })).toBeNull();
    await advance(3_999);
    expectReads(1);
    await advance(1);
    expectReads(2);
    expect(screen.queryByText(BUSY_TEXTS[lang])).toBeNull();
    expect(summary(lang).textContent).toBe(text.delivered);
  });

  it("leaves a button when the API is still busy", async () => {
    read.mockRejectedValue(busy());
    await open(lang);
    await advance(2_000);
    expectReads(2);
    await advance(DELIVERY_POLL_LIMIT_MS);
    expectReads(2);
    expect(screen.getByText(BUSY_TEXTS[lang])).toBeVisible();

    // Asking again reads once. The window, started at the first read, is over:
    // no automatic read is scheduled after its end.
    await click(text.retry);
    expectReads(3);
    await advance(DELIVERY_POLL_LIMIT_MS);
    expectReads(3);
    expect(screen.getByRole("button", { name: text.retry })).toBeVisible();
  });

  it("has a button after another failure", async () => {
    read.mockRejectedValueOnce(down());
    await open(lang);
    expect(screen.getByText(text.failed)).toBeVisible();
    await advance(DELIVERY_POLL_LIMIT_MS);
    expectReads(1);
    await click(text.retry);
    expectReads(2);
    expect(screen.queryByText(text.failed)).toBeNull();
    expect(summary(lang)).toHaveTextContent(text.empty);
  });

  it("keeps the known deliveries when a later read fails, except for a 404", async () => {
    read.mockResolvedValueOnce(answer(["SMS", "PENDING"]));
    read.mockRejectedValueOnce(down());
    read.mockRejectedValueOnce(new ApiError(404, "NOT_FOUND", "No"));
    await open(lang);
    await click(text.show);
    await advance(DELIVERY_POLL_MS);
    expect(screen.getByText(text.failed)).toBeVisible();
    expect(screen.getByRole("button", { name: text.retry })).toBeVisible();
    expect(summary(lang).textContent).toBe(text.pending);
    expect(screen.getByText("Patiente Secrète 1")).toBeVisible();

    await advance(DELIVERY_POLL_MS);
    expect(screen.queryByText(text.failed)).toBeNull();
    expect(summary(lang).textContent).toBe(text.unavailable);
    expect(summary(lang)).toHaveAttribute("aria-live", "polite");
    expect(document.body).not.toHaveTextContent("Patiente Secrète");
    expect(document.body).not.toHaveTextContent("4821");
    expect(screen.queryByRole("button", { name: text.hide })).toBeNull();
    await advance(DELIVERY_POLL_LIMIT_MS);
    expectReads(3);
    expect(screen.queryByText(text.paused)).toBeNull();
  });

  it("has a button after an invalid response", async () => {
    read.mockResolvedValueOnce(raw({ items: null }));
    await open(lang);
    expect(section(lang).getByRole("alert")).toHaveTextContent(text.invalid);
    await click(text.retry);
    expectReads(2);
    expect(screen.queryByText(text.invalid)).toBeNull();
    expect(summary(lang)).toHaveTextContent(text.empty);
  });

  it("names a status that it does not know", async () => {
    read.mockResolvedValueOnce(
      raw({
        items: [
          ...altered({ status: "BOUNCED" }).items,
          ...answer(["SMS", "DELIVERED"]).items,
        ],
      }),
    );
    await open(lang);
    expect(summary(lang).textContent).toBe(text.oneUnknown);
    await click(text.show);
    expect(screen.getByText(text.unknown)).toBeVisible();
    // Not in progress.
    await advance(DELIVERY_POLL_LIMIT_MS);
    expectReads(1);
    expect(screen.queryByText(text.paused)).toBeNull();
  });

  it("counts several unknown statuses, missing or named as a method", async () => {
    read.mockResolvedValue(
      raw({
        items: [undefined, null, "toString"].flatMap(
          (status) => altered({ status }).items,
        ),
      }),
    );
    await open(lang);
    expect(summary(lang).textContent).toBe(text.manyUnknown);
    await click(text.show);
    expect(screen.getAllByText(text.unknown)).toHaveLength(3);
  });

  it("says that it is paused after 30 minutes, and starts again", async () => {
    read.mockResolvedValue(answer(["SMS", "PENDING"]));
    await open(lang);
    await advance(DELIVERY_POLL_LIMIT_MS - 1);
    expect(screen.queryByText(text.paused)).toBeNull();
    expect(screen.queryByRole("button", { name: text.refresh })).toBeNull();
    await advance(1);
    expect(screen.getByText(text.paused)).toBeVisible();
    expect(screen.getByText(text.paused).closest("[aria-live=polite]")).not.toBeNull();
    expect(summary(lang).textContent).toBe(text.pending);
    read.mockClear();
    await advance(DELIVERY_POLL_LIMIT_MS);
    expectReads(0);

    await click(text.refresh);
    expectReads(1);
    expect(screen.queryByText(text.paused)).toBeNull();
    expect(screen.queryByRole("button", { name: text.refresh })).toBeNull();
    await advance(DELIVERY_POLL_MS);
    expectReads(2);
    await advance(DELIVERY_POLL_LIMIT_MS);
    expect(screen.getByText(text.paused)).toBeVisible();
  });

  it("reads again once by itself after a rate limit, and says so", async () => {
    read.mockRejectedValue(limited());
    await open(lang);
    expect(screen.getByText(text.limited)).toBeVisible();
    expect(screen.queryByText(text.failed)).toBeNull();
    expect(screen.queryByRole("button", { name: text.retry })).toBeNull();
    await advance(29_999);
    expectReads(1);
    await advance(1);
    expectReads(2);
    await advance(DELIVERY_POLL_LIMIT_MS);
    expectReads(2);
    expect(screen.getByText(text.limited)).toBeVisible();
    expect(screen.getByRole("button", { name: text.retry })).toBeVisible();
  });

  it("only loses the deliveries when they crash, and tries again", async () => {
    vi.spyOn(console, "error").mockImplementation(() => {});
    read.mockResolvedValue(answer(["SMS", "DELIVERED"]));
    renderInLanguage(
      lang,
      <>
        <p>Dashboard</p>
        {view()}
      </>,
    );
    await advance(0);
    clock.broken = true;
    await click(text.show);
    expect(screen.getByText("Dashboard")).toBeVisible();
    expect(section(lang).getByRole("alert")).toHaveTextContent(text.invalid);
    expect(screen.queryByText("Patiente Secrète 1")).toBeNull();

    clock.broken = false;
    await click(text.retry);
    expectReads(2);
    expect(summary(lang).textContent).toBe(text.delivered);
    await click(text.show);
    expect(screen.getByText("Patiente Secrète 1")).toBeVisible();
  });
});

describe("a response that does not follow the contract", () => {
  it.each([
    ["null", null],
    ["a text", "Patiente Secrète"],
    ["a list", []],
    ["no items", { summary: {} }],
    ["items that are not a list", { items: { length: 0 } }],
    ["an item that is null", { items: [null] }],
    ["an item without a recipient", altered({ recipient: undefined })],
    ["a recipient that is null", altered({ recipient: null })],
    ["a recipient without a name", altered({ recipient: { maskedContact: "•" } })],
    ["a contact that is no text", altered({ recipient: { displayName: "A", maskedContact: 5 } })],
    ["an error code that is null", altered({ status: "FAILED", errorCode: null })],
    ["an error code that is a number", altered({ status: "FAILED", errorCode: 30003 })],
    ["an error code of the application", altered({ status: "FAILED", errorCode: "PROVIDER_30006" })],
    ["an error code of the application for Twilio", altered({ status: "FAILED", errorCode: "TWILIO_21610" })],
    ["an error code that is too long", altered({ status: "FAILED", errorCode: "123456789" })],
  ])("is an error (%s)", async (_, body) => {
    read.mockResolvedValue(raw(body));
    await open();
    expect(screen.getByText(TEXTS.fr.invalid)).toBeVisible();
    expect(screen.getByRole("button", { name: TEXTS.fr.retry })).toBeVisible();
    expect(summary()).toBeEmptyDOMElement();
  });

  it("is an error when it is not JSON", async () => {
    read.mockRejectedValue(new ApiError(200, null, "Invalid JSON response"));
    await open();
    expect(screen.getByText(TEXTS.fr.invalid)).toBeVisible();
    expect(screen.queryByText(TEXTS.fr.failed)).toBeNull();
  });

  it("keeps the known deliveries while polling, and goes on", async () => {
    read.mockResolvedValueOnce(answer(["SMS", "PENDING"]));
    read.mockResolvedValueOnce(raw({}));
    read.mockResolvedValue(answer(["SMS", "DELIVERED"]));
    await open();
    await click(TEXTS.fr.show);
    await advance(DELIVERY_POLL_MS);
    expect(screen.getByText(TEXTS.fr.invalid)).toBeVisible();
    expect(summary().textContent).toBe("1 en attente");
    expect(screen.getByText("Patiente Secrète 1")).toBeVisible();
    await advance(DELIVERY_POLL_MS);
    expect(screen.queryByText(TEXTS.fr.invalid)).toBeNull();
    expect(summary().textContent).toBe("1 livré");
  });

  it("shows the response of the backend contract", async () => {
    read.mockResolvedValue({
      summary: { pending: 0, sent: 1, delivered: 1, failed: 2 },
      items: [
        {
          id: 42,
          channel: "SMS",
          recipient: { displayName: "Alice Martin", maskedContact: "•••-•••-1234" },
          status: "DELIVERED",
          updatedAt: "2026-12-29T15:13:05Z",
        },
        {
          id: 43,
          channel: "SMS",
          recipient: { displayName: "Bruno Gagnon", maskedContact: "•••-•••-2345" },
          status: "FAILED",
          updatedAt: "2026-12-29T15:13:06.123456Z",
          errorCode: "30003",
        },
        {
          id: 44,
          channel: "EMAIL",
          recipient: { displayName: "Chloe Roy", maskedContact: "c•••@example.test" },
          status: "SENT",
          updatedAt: "2026-12-29T15:13:07Z",
        },
        {
          id: 45,
          channel: "SMS",
          recipient: { displayName: "David Tremblay", maskedContact: "•••-•••-4567" },
          status: "FAILED",
          updatedAt: "2026-12-29T15:13:08Z",
        },
        {
          id: 46,
          channel: "EMAIL",
          recipient: { displayName: "Eve Roy", maskedContact: "e•••@example.test" },
          status: "CANCELLED",
          updatedAt: "2026-12-29T15:13:09Z",
        },
      ],
    });
    await open();
    expect(screen.queryByText(TEXTS.fr.invalid)).toBeNull();
    expect(summary().textContent).toBe(
      "1 livré · 1 envoyé · 2 échecs · 1 annulé",
    );
    await click(TEXTS.fr.show);
    expect(section().getAllByRole("listitem")).toHaveLength(5);
    expect(screen.getByText("•••-•••-2345")).toBeVisible();
    expect(document.documentElement.outerHTML).not.toContain("30003");
  });

  it("does not need the summary", async () => {
    read.mockResolvedValue(raw({ items: answer(["SMS", "DELIVERED"]).items }));
    await open();
    expect(summary().textContent).toBe("1 livré");
  });

  it("counts cancelled items itself, and accepts items without errorCode", async () => {
    // As the API answers: errorCode is left out when there is no error, and
    // cancelled notifications are in no field of the summary.
    const items = answer(
      ["SMS", "DELIVERED"],
      ["SMS", "CANCELLED"],
      ["EMAIL", "SENT"],
    ).items.map(({ errorCode, ...item }) => {
      void errorCode;
      return item;
    });
    read.mockResolvedValue(
      raw({
        summary: { pending: 0, sent: 1, delivered: 1, failed: 0 },
        items,
      }),
    );
    await open();
    expect(summary().textContent).toBe("1 livré · 1 envoyé · 1 annulé");
    await click(TEXTS.fr.show);
    expect(section().getAllByRole("listitem")).toHaveLength(3);
    expect(screen.getByText(TEXTS.fr.status.CANCELLED)).toBeVisible();
  });

  it.each(["PIGEON", "BOTH", "toString", undefined])(
    "shows an unknown channel without naming it (%s)",
    async (channel) => {
      read.mockResolvedValue(altered({ channel }));
      await open();
      await click(TEXTS.fr.show);
      const line = section().getByRole("listitem");
      // Only an SMS can be shown as delivered.
      expect(within(line).getByText("Envoyé")).toBeVisible();
      expect(within(line).queryByText("Livré")).toBeNull();
      expect(line.querySelector(".sr-only")).toBeNull();
      // The first image is the icon of the channel, the other one is the badge.
      expect(line.querySelector("svg")).toBeEmptyDOMElement();
    },
  );

  it.each([undefined, null, "", "nonsense", 5])(
    "shows a dash for an update that has no date (%s)",
    async (updatedAt) => {
      read.mockResolvedValue(altered({ updatedAt }));
      await open();
      await click(TEXTS.fr.show);
      const line = section().getByRole("listitem");
      expect(within(line).getByText("—")).toBeVisible();
      expect(line.querySelector("time")).toBeNull();
    },
  );
});

describe("polling", () => {
  it("reads every 5 seconds until everything is final", async () => {
    read.mockResolvedValueOnce(answer(["SMS", "PENDING"]));
    read.mockResolvedValueOnce(answer(["SMS", "SENT"]));
    read.mockResolvedValue(answer(["SMS", "DELIVERED"]));
    await open();
    await advance(4_999);
    expectReads(1);
    await advance(1);
    expectReads(2);
    expect(summary().textContent).toBe("1 envoyé");
    await advance(5_000);
    expectReads(3);
    expect(summary().textContent).toBe("1 livré");
    await advance(60_000);
    await setVisibility("hidden");
    await setVisibility("visible");
    expectReads(3);
  });

  it.each([
    ["EMAIL", "PENDING", true],
    ["EMAIL", "SENT", false],
    ["EMAIL", "DELIVERED", false],
    ["SMS", "FAILED", false],
    ["SMS", "CANCELLED", false],
  ] as const)("depends on what is final (%s, %s)", async (channel, status, polls) => {
    read.mockResolvedValue(answer([channel, status], ["SMS", "DELIVERED"]));
    await open();
    await advance(DELIVERY_POLL_MS);
    expectReads(polls ? 2 : 1);
  });

  it("reads every 5 seconds for 2 minutes, then every 30 until 10, then every 60 until 30 minutes", async () => {
    read.mockResolvedValue(answer(["SMS", "SENT"]));
    await open();
    const times: number[] = [];
    read.mockImplementation(async () => {
      times.push((Date.now() - NOW.getTime()) / 1_000);
      return answer(["SMS", "SENT"]);
    });
    await advance(1_800_000);
    expect(times).toEqual([
      ...Array.from({ length: 24 }, (_, index) => 5 * (index + 1)),
      ...Array.from({ length: 16 }, (_, index) => 120 + 30 * (index + 1)),
      ...Array.from({ length: 19 }, (_, index) => 600 + 60 * (index + 1)),
    ]);
    expect(screen.getByText(TEXTS.fr.paused)).toBeVisible();
    await advance(1_800_000);
    await setVisibility("hidden");
    await setVisibility("visible");
    expect(times).toHaveLength(59);
  });

  it("counts the 30 minutes from the first successful read, not from a busy one", async () => {
    read.mockRejectedValueOnce(busy(30));
    read.mockResolvedValue(answer(["SMS", "SENT"]));
    await open();
    // The busy answer waited 30 seconds before the first successful read.
    await advance(30_000 + DELIVERY_POLL_LIMIT_MS - 1);
    expect(screen.queryByText(TEXTS.fr.paused)).toBeNull();
    await advance(1);
    expect(screen.getByText(TEXTS.fr.paused)).toBeVisible();
  });

  it("sees the result of a late retry, then stops without a word", async () => {
    read.mockResolvedValue(answer(["SMS", "PENDING"]));
    await open();
    await advance(450_000);
    read.mockResolvedValue(answer(["SMS", "DELIVERED"]));
    await advance(DELIVERY_SLOW_POLL_MS);
    expect(summary().textContent).toBe("1 livré");
    read.mockClear();
    await advance(DELIVERY_POLL_LIMIT_MS);
    expectReads(0);
    expect(screen.queryByText(TEXTS.fr.paused)).toBeNull();
  });

  it("leaves a single button when the last read of the window failed", async () => {
    read.mockResolvedValue(answer(["SMS", "PENDING"]));
    await open();
    read.mockRejectedValue(down());
    await advance(DELIVERY_POLL_LIMIT_MS);
    expect(screen.getByText(TEXTS.fr.paused)).toBeVisible();
    expect(screen.queryByRole("button", { name: TEXTS.fr.refresh })).toBeNull();
    read.mockReset().mockResolvedValue(answer(["SMS", "PENDING"]));
    await click(TEXTS.fr.retry);
    // Réessayer reads once, but does not start a new window.
    expectReads(1);
    expect(screen.getByText(TEXTS.fr.paused)).toBeVisible();
    await advance(DELIVERY_POLL_MS);
    expectReads(1);
    await click(TEXTS.fr.refresh);
    expect(screen.queryByText(TEXTS.fr.paused)).toBeNull();
    await advance(DELIVERY_POLL_MS);
    expectReads(3);
  });

  it("counts the time spent hidden in the 30 minutes", async () => {
    read.mockResolvedValue(answer(["SMS", "SENT"]));
    await open();
    await setVisibility("hidden");
    await advance(DELIVERY_POLL_LIMIT_MS);
    await setVisibility("visible");
    expect(screen.getByText(TEXTS.fr.paused)).toBeVisible();
    await advance(DELIVERY_POLL_LIMIT_MS);
    expectReads(1);
  });

  it("new version without new items → same window", async () => {
    read.mockResolvedValue(answer(["SMS", "SENT"]));
    const update = await openAlone();
    await advance(DELIVERY_POLL_LIMIT_MS);
    expect(screen.getByText(TEXTS.fr.paused)).toBeVisible();
    read.mockClear();
    // A new version reads once, but the window stays over until the user asks.
    await update("2");
    expectReads(1);
    await advance(DELIVERY_POLL_LIMIT_MS);
    expectReads(1);
    expect(screen.getByText(TEXTS.fr.paused)).toBeVisible();

    read.mockClear();
    await click(TEXTS.fr.refresh);
    expectReads(1);
    expect(screen.queryByText(TEXTS.fr.paused)).toBeNull();
    await advance(DELIVERY_FAST_PHASE_MS);
    expectReads(25);
  });

  it("new items after 30 min → new window, failure shown", async () => {
    read.mockResolvedValue(answer(["SMS", "PENDING"]));
    const update = await openAlone();
    await advance(DELIVERY_POLL_LIMIT_MS);
    expect(screen.getByText(TEXTS.fr.paused)).toBeVisible();
    expect(summary().textContent).toBe("1 en attente");

    // The version change reads once, even while paused, and finds the new wave.
    read.mockResolvedValue(
      withIds(answer(["SMS", "FAILED"], ["SMS", "PENDING"]), 1, 2),
    );
    await update("2");
    expect(summary().textContent).toBe("1 en attente · 1 échec");
    expect(screen.queryByText(TEXTS.fr.paused)).toBeNull();
    read.mockClear();
    await advance(DELIVERY_POLL_MS);
    expectReads(1);
    // A new window of 30 minutes, counted from the read that found the wave.
    await advance(DELIVERY_POLL_LIMIT_MS - DELIVERY_POLL_MS - 1);
    expect(screen.queryByText(TEXTS.fr.paused)).toBeNull();
    await advance(1);
    expect(screen.getByText(TEXTS.fr.paused)).toBeVisible();
  });

  it("opens at most 10 windows for new waves in one panel", async () => {
    read.mockResolvedValue(answer(["SMS", "PENDING"]));
    const update = await openAlone();
    for (let wave = 2; wave <= DELIVERY_MAX_WINDOWS; wave++) {
      await advance(DELIVERY_POLL_LIMIT_MS);
      expect(screen.getByText(TEXTS.fr.paused)).toBeVisible();
      read.mockResolvedValue(
        withIds(answer(["SMS", "PENDING"]), wave),
      );
      await update(String(wave));
      expect(screen.queryByText(TEXTS.fr.paused)).toBeNull();
    }
    await advance(DELIVERY_POLL_LIMIT_MS);
    expect(screen.getByText(TEXTS.fr.paused)).toBeVisible();
    read.mockResolvedValue(
      withIds(answer(["SMS", "PENDING"]), DELIVERY_MAX_WINDOWS + 1),
    );
    await update(String(DELIVERY_MAX_WINDOWS + 1));
    // The cap is reached: the normal pause, with Actualiser.
    expect(screen.getByText(TEXTS.fr.paused)).toBeVisible();
    read.mockClear();
    await advance(DELIVERY_POLL_LIMIT_MS);
    expectReads(0);
    await click(TEXTS.fr.refresh);
    expectReads(1);
    expect(screen.queryByText(TEXTS.fr.paused)).toBeNull();
  });

  it("says the pause on time when a Retry-After goes past the end of the window", async () => {
    read.mockResolvedValue(answer(["SMS", "PENDING"]));
    await open();
    // Hidden, the window goes on; visible again near its end, it reads at once.
    await setVisibility("hidden");
    await advance(DELIVERY_POLL_LIMIT_MS - 20_000);
    read.mockRejectedValueOnce(busy(30));
    await setVisibility("visible");
    // Busy, with a Retry-After of 30 s: past the end of the window.
    expectReads(2);
    await advance(20_000 - 1);
    expect(screen.queryByText(TEXTS.fr.paused)).toBeNull();
    await advance(1);
    expect(screen.getByText(TEXTS.fr.paused)).toBeVisible();
    await advance(DELIVERY_POLL_LIMIT_MS);
    expectReads(2);
  });

  it("does not restart the window after Réessayer followed by failures", async () => {
    read.mockResolvedValue(answer(["SMS", "PENDING"]));
    await open();
    read.mockRejectedValue(down());
    await advance(DELIVERY_POLL_LIMIT_MS);
    expect(screen.getByText(TEXTS.fr.paused)).toBeVisible();
    await click(TEXTS.fr.retry);
    expectReads(2 + 59);
    // Still paused: the failed reads that follow do not go on for 30 minutes.
    expect(screen.getByText(TEXTS.fr.paused)).toBeVisible();
    const total = read.mock.calls.length;
    await advance(DELIVERY_POLL_LIMIT_MS);
    expectReads(total);
  });

  it("reads nothing and shows the pause on time when a version change waits past the window end", async () => {
    read.mockResolvedValue(answer(["SMS", "PENDING"]));
    const update = await openAlone();
    await setVisibility("hidden");
    await advance(DELIVERY_POLL_LIMIT_MS - 20_000);
    read.mockRejectedValueOnce(busy(30));
    await setVisibility("visible");
    expectReads(2);

    // A new version, during the window, would wait for Retry-After past its end.
    await advance(5_000);
    await update("2");
    expectReads(2);
    await advance(15_000 - 1);
    expect(screen.queryByText(TEXTS.fr.paused)).toBeNull();
    await advance(1);
    expect(screen.getByText(TEXTS.fr.paused)).toBeVisible();
    await advance(DELIVERY_POLL_LIMIT_MS);
    expectReads(2);
  });

  it("also respects the window end for a version change after an earlier Réessayer", async () => {
    read.mockResolvedValue(answer(["SMS", "PENDING"]));
    const update = await openAlone();
    read.mockRejectedValueOnce(down());
    await advance(DELIVERY_POLL_MS);
    await click(TEXTS.fr.retry);
    expectReads(3);

    await setVisibility("hidden");
    await advance(DELIVERY_POLL_LIMIT_MS - DELIVERY_POLL_MS - 20_000);
    read.mockRejectedValueOnce(busy(30));
    await setVisibility("visible");
    expectReads(4);
    await update("2");
    await advance(20_000);
    expect(screen.getByText(TEXTS.fr.paused)).toBeVisible();
    await advance(DELIVERY_POLL_LIMIT_MS);
    expectReads(4);
  });

  it("empty, then 30 min pass, then a pending id arrives, then it turns FAILED and FAILED is shown", async () => {
    read.mockResolvedValue(answer());
    const update = await openAlone();
    expect(summary().textContent).toBe(TEXTS.fr.empty);
    await advance(DELIVERY_POLL_LIMIT_MS);
    expectReads(1);

    read.mockResolvedValue(answer(["SMS", "PENDING"]));
    await update("2");
    expectReads(2);
    expect(summary().textContent).toBe("1 en attente");
    expect(screen.queryByText(TEXTS.fr.paused)).toBeNull();

    read.mockResolvedValue(answer(["SMS", "FAILED"]));
    await advance(DELIVERY_POLL_MS);
    expectReads(3);
    expect(summary().textContent).toContain("1 échec");
    expect(screen.queryByText(TEXTS.fr.paused)).toBeNull();
  });

  it("shows no pause when a read after the window finds every item final", async () => {
    read.mockResolvedValue(answer(["SMS", "PENDING"]));
    const update = await openAlone();
    await advance(DELIVERY_POLL_LIMIT_MS);
    expect(screen.getByText(TEXTS.fr.paused)).toBeVisible();

    read.mockResolvedValue(answer(["SMS", "DELIVERED"]));
    await update("2");
    expect(summary().textContent).toBe("1 livré");
    expect(screen.queryByText(TEXTS.fr.paused)).toBeNull();
    expect(
      screen.queryByRole("button", { name: TEXTS.fr.refresh }),
    ).toBeNull();
    read.mockClear();
    await advance(DELIVERY_POLL_LIMIT_MS);
    expectReads(0);
  });

  it("shows no pause when a read after the window answers 404", async () => {
    read.mockResolvedValue(answer(["SMS", "PENDING"]));
    const update = await openAlone();
    await advance(DELIVERY_POLL_LIMIT_MS);
    expect(screen.getByText(TEXTS.fr.paused)).toBeVisible();

    read.mockRejectedValue(new ApiError(404, "NOT_FOUND", "No"));
    await update("2");
    expect(summary().textContent).toBe(TEXTS.fr.unavailable);
    expect(screen.queryByText(TEXTS.fr.paused)).toBeNull();
    expect(
      screen.queryByRole("button", { name: TEXTS.fr.refresh }),
    ).toBeNull();
  });

  it("counts a new wave found when the tab becomes visible after a hidden manual window ended", async () => {
    read.mockResolvedValue(answer(["SMS", "PENDING"]));
    const update = await openAlone();
    await advance(DELIVERY_POLL_LIMIT_MS);
    expect(screen.getByText(TEXTS.fr.paused)).toBeVisible();

    // Window 2, opened by Actualiser: all its reads fail.
    read.mockRejectedValue(down());
    await click(TEXTS.fr.refresh);
    await setVisibility("hidden");
    read.mockClear();
    await advance(DELIVERY_POLL_LIMIT_MS);
    expectReads(0);

    // The offers change while the tab is still hidden: the read waits.
    read.mockResolvedValue(withIds(answer(["SMS", "PENDING"]), 3));
    await update("3");
    expectReads(0);
    await setVisibility("visible");
    // One read reveals the new wave, which opens window 3.
    expectReads(1);
    expect(screen.queryByText(TEXTS.fr.paused)).toBeNull();
    await advance(DELIVERY_POLL_MS);
    expectReads(2);

    // Windows 4 to 10.
    for (let wave = 4; wave <= DELIVERY_MAX_WINDOWS; wave++) {
      await advance(DELIVERY_POLL_LIMIT_MS);
      expect(screen.getByText(TEXTS.fr.paused)).toBeVisible();
      read.mockResolvedValue(withIds(answer(["SMS", "PENDING"]), wave));
      await update(String(wave));
      expect(screen.queryByText(TEXTS.fr.paused)).toBeNull();
    }

    // The cap is reached: a further wave keeps the pause, with no polling.
    await advance(DELIVERY_POLL_LIMIT_MS);
    expect(screen.getByText(TEXTS.fr.paused)).toBeVisible();
    read.mockResolvedValue(
      withIds(answer(["SMS", "PENDING"]), DELIVERY_MAX_WINDOWS + 1),
    );
    await update("last");
    expect(screen.getByText(TEXTS.fr.paused)).toBeVisible();
    read.mockClear();
    await advance(DELIVERY_POLL_LIMIT_MS);
    expectReads(0);
  });

  it("opens a new window for a new wave after Actualiser was followed only by failures", async () => {
    read.mockResolvedValue(answer(["SMS", "PENDING"]));
    const update = await openAlone();
    await advance(DELIVERY_POLL_LIMIT_MS);
    expect(screen.getByText(TEXTS.fr.paused)).toBeVisible();

    read.mockRejectedValue(down());
    await click(TEXTS.fr.refresh);
    await advance(DELIVERY_POLL_LIMIT_MS);
    expect(screen.getByText(TEXTS.fr.paused)).toBeVisible();

    read.mockResolvedValue(withIds(answer(["SMS", "PENDING"]), 2));
    await update("2");
    expect(screen.queryByText(TEXTS.fr.paused)).toBeNull();
    read.mockClear();
    await advance(DELIVERY_POLL_MS);
    expectReads(1);
    await advance(DELIVERY_POLL_LIMIT_MS - DELIVERY_POLL_MS - 1);
    expect(screen.queryByText(TEXTS.fr.paused)).toBeNull();
    await advance(1);
    expect(screen.getByText(TEXTS.fr.paused)).toBeVisible();
  });

  it("counts Actualiser once when its answer brings new ids", async () => {
    read.mockResolvedValue(answer(["SMS", "PENDING"]));
    const update = await openAlone();
    await advance(DELIVERY_POLL_LIMIT_MS);
    expect(screen.getByText(TEXTS.fr.paused)).toBeVisible();

    // Window 2: the manual refresh and its new id are the same window.
    read.mockResolvedValue(withIds(answer(["SMS", "PENDING"]), 2));
    await click(TEXTS.fr.refresh);
    expect(screen.queryByText(TEXTS.fr.paused)).toBeNull();

    // Windows 3 to 10 are still available to new waves.
    for (let wave = 3; wave <= DELIVERY_MAX_WINDOWS; wave++) {
      await advance(DELIVERY_POLL_LIMIT_MS);
      expect(screen.getByText(TEXTS.fr.paused)).toBeVisible();
      read.mockResolvedValue(withIds(answer(["SMS", "PENDING"]), wave));
      await update(String(wave));
      expect(screen.queryByText(TEXTS.fr.paused)).toBeNull();
    }

    await advance(DELIVERY_POLL_LIMIT_MS);
    read.mockResolvedValue(
      withIds(answer(["SMS", "PENDING"]), DELIVERY_MAX_WINDOWS + 1),
    );
    await update("last");
    expect(screen.getByText(TEXTS.fr.paused)).toBeVisible();
  });

  it("counts the windows opened by Actualiser toward the 10 windows", async () => {
    read.mockResolvedValue(answer(["SMS", "PENDING"]));
    const update = await openAlone();
    for (let window = 2; window <= DELIVERY_MAX_WINDOWS; window++) {
      await advance(DELIVERY_POLL_LIMIT_MS);
      expect(screen.getByText(TEXTS.fr.paused)).toBeVisible();
      await click(TEXTS.fr.refresh);
      expect(screen.queryByText(TEXTS.fr.paused)).toBeNull();
    }
    await advance(DELIVERY_POLL_LIMIT_MS);
    expect(screen.getByText(TEXTS.fr.paused)).toBeVisible();

    // The manual windows used up the cap: a new wave opens no other one.
    read.mockResolvedValue(withIds(answer(["SMS", "PENDING"]), 2));
    await update("2");
    expect(screen.getByText(TEXTS.fr.paused)).toBeVisible();
    read.mockClear();
    await advance(DELIVERY_POLL_LIMIT_MS);
    expectReads(0);
  });

  it("keeps its end when a new version is followed by failures", async () => {
    read.mockResolvedValue(answer(["SMS", "PENDING"]));
    const update = await openAlone();
    await advance(60_000);
    // The read triggered by the new version fails too.
    read.mockRejectedValue(down());
    await update("2");
    const before = read.mock.calls.length;
    await advance(DELIVERY_POLL_LIMIT_MS - 60_000 - 1);
    expect(screen.queryByText(TEXTS.fr.paused)).toBeNull();
    await advance(1);
    expect(screen.getByText(TEXTS.fr.paused)).toBeVisible();
    const reads = read.mock.calls.length - before;
    // 12 reads left at 5 s, 16 at 30 s, then 20 at 60 s.
    expect(reads).toBeLessThanOrEqual(48);
    expect(reads).toBeGreaterThan(30);
    const total = read.mock.calls.length;
    await advance(DELIVERY_POLL_LIMIT_MS);
    expectReads(total);
  });

  it("ignores an older answer that arrives after a newer one", async () => {
    let answerLate: (response: SlotDeliveriesResponse) => void = () => {};
    read.mockReturnValueOnce(
      new Promise((resolve) => {
        answerLate = resolve;
      }),
    );
    read.mockResolvedValue(answer(["SMS", "DELIVERED"]));
    const update = await openAlone();
    await update("2");
    expect(summary().textContent).toBe("1 livré");
    await act(async () => {
      answerLate(answer(["SMS", "PENDING"]));
      await vi.advanceTimersByTimeAsync(0);
    });
    expect(summary().textContent).toBe("1 livré");
    await advance(DELIVERY_POLL_MS);
    expectReads(2);
  });

  it("ignores an older failure that arrives after a newer answer", async () => {
    let failLate: (error: unknown) => void = () => {};
    read.mockReturnValueOnce(
      new Promise((_, reject) => {
        failLate = reject;
      }),
    );
    read.mockResolvedValue(answer(["SMS", "DELIVERED"]));
    const update = await openAlone();
    await update("2");
    expect(summary().textContent).toBe("1 livré");
    await act(async () => {
      failLate(new ApiError(404, null, "Gone"));
      await vi.advanceTimersByTimeAsync(0);
    });
    expect(summary().textContent).toBe("1 livré");
    expect(screen.queryByText(TEXTS.fr.failed)).toBeNull();
    expect(screen.queryByRole("button", { name: TEXTS.fr.retry })).toBeNull();
  });

  it("pauses while hidden, and reads at once when visible again", async () => {
    read.mockResolvedValue(answer(["SMS", "SENT"]));
    await open();
    await setVisibility("hidden");
    await advance(30_000);
    expectReads(1);
    await setVisibility("visible");
    expectReads(2);
    await advance(DELIVERY_POLL_MS);
    expectReads(3);
  });

  it("aborts its read when hidden, even the first one, and does it again", async () => {
    read.mockReturnValueOnce(new Promise(() => {}));
    await open();
    await setVisibility("hidden");
    expect(read.mock.calls[0][1]!.aborted).toBe(true);
    await advance(30_000);
    expectReads(1);
    await setVisibility("visible");
    expectReads(2);
    expect(summary()).toHaveTextContent(TEXTS.fr.empty);
  });

  it("waits for a slow answer, and aborts it when unmounted", async () => {
    read.mockResolvedValueOnce(answer(["SMS", "SENT"]));
    read.mockReturnValue(new Promise(() => {}));
    await open();
    await advance(DELIVERY_POLL_MS * 3);
    expectReads(2);
    const signal = read.mock.calls[1][1]!;
    expect(signal.aborted).toBe(false);
    cleanup();
    expect(signal.aborted).toBe(true);
    await advance(DELIVERY_POLL_LIMIT_MS);
    expectReads(2);
  });

  it("holds while a read of the dashboard is coming", async () => {
    read.mockResolvedValue(answer(["SMS", "SENT"]));
    const update = await openAlone();
    await update("1", true);
    await advance(30_000);
    await setVisibility("hidden");
    await setVisibility("visible");
    expectReads(1);
    await update("2");
    expectReads(2);
    await advance(DELIVERY_POLL_MS);
    expectReads(3);
  });

  it.each([401, 403])("stops after a %i, and reports it", async (status) => {
    read.mockResolvedValueOnce(answer(["SMS", "SENT"]));
    const denied = new ApiError(status, null, "No");
    read.mockRejectedValue(denied);
    await open();
    await advance(DELIVERY_POLL_LIMIT_MS);
    await setVisibility("hidden");
    await setVisibility("visible");
    expectReads(2);
    expect(onError).toHaveBeenCalledExactlyOnceWith(denied);
    expect(summary().textContent).toBe("1 envoyé");
  });

  it("retries a busy poll once, then goes on", async () => {
    read.mockResolvedValue(answer(["SMS", "SENT"]));
    await open();
    read.mockRejectedValueOnce(busy(10));
    await advance(DELIVERY_POLL_MS);
    expect(screen.getByText(BUSY_TEXTS.fr)).toBeVisible();
    expect(summary().textContent).toBe("1 envoyé");
    await advance(9_999);
    expectReads(2);
    await advance(1);
    expectReads(3);
    expect(screen.queryByText(BUSY_TEXTS.fr)).toBeNull();
    await advance(DELIVERY_POLL_MS);
    expectReads(4);
  });
});

describe("a busy API", () => {
  it("is left alone for a short default delay without Retry-After", async () => {
    read.mockRejectedValueOnce(busy(null));
    await open();
    await advance(DEFAULT_BUSY_DELAY_MS - 1);
    expectReads(1);
    await advance(1);
    expectReads(2);
  });

  it("is left alone while the page is hidden, and for its whole delay", async () => {
    read.mockRejectedValueOnce(busy(20));
    await open();
    await setVisibility("hidden");
    await advance(10_000);
    await setVisibility("visible");
    await advance(9_999);
    expectReads(1);
    await advance(1);
    expectReads(2);
  });

  it.each([
    ["busy", busy(20), BUSY_TEXTS.fr],
    ["rate limited", limited(20), TEXTS.fr.limited],
  ])("is left alone for its whole delay despite a new version (%s)", async (_, error, message) => {
    read.mockRejectedValueOnce(error);
    read.mockResolvedValue(answer(["SMS", "DELIVERED"]));
    const update = await openAlone();
    await advance(10_000);
    await update("2");
    expect(screen.getByText(message)).toBeVisible();
    expect(screen.queryByRole("button", { name: TEXTS.fr.retry })).toBeNull();
    await advance(9_999);
    expectReads(1);
    await advance(1);
    expectReads(2);
    expect(screen.queryByText(message)).toBeNull();
    expect(summary().textContent).toBe("1 livré");
  });

  it.each([
    ["busy", () => busy(30)],
    ["rate limited", () => limited(30)],
  ] as const)("reads once when asked during a Retry-After wait (%s)", async (_, fail) => {
    read.mockRejectedValue(fail());
    await open();
    // The automatic retry fails too: the button is left, and its wait starts again.
    await advance(30_000);
    expectReads(2);
    await advance(1_000);
    read.mockResolvedValue(answer(["SMS", "PENDING"]));
    await click(TEXTS.fr.retry);
    // Exactly one immediate read, although the wait is not over.
    expectReads(3);
    await advance(DELIVERY_POLL_MS - 1);
    expectReads(3);
    await advance(1);
    expectReads(4);
    await advance(DELIVERY_POLL_MS);
    expectReads(5);
  });

  it("retries by itself after Retry-After when Réessayer meets a busy API during the window", async () => {
    read.mockResolvedValue(answer(["SMS", "PENDING"]));
    await open();
    read.mockRejectedValueOnce(down());
    await advance(DELIVERY_POLL_MS);
    expectReads(2);

    read.mockRejectedValueOnce(busy(10));
    await click(TEXTS.fr.retry);
    expectReads(3);
    expect(screen.getByText(BUSY_TEXTS.fr)).toBeVisible();
    await advance(10_000 - 1);
    expectReads(3);
    await advance(1);
    expectReads(4);
    expect(screen.queryByText(BUSY_TEXTS.fr)).toBeNull();
    expect(summary().textContent).toBe("1 en attente");

    // The window did not start again: it ends 30 minutes after the first read.
    await advance(DELIVERY_POLL_LIMIT_MS - DELIVERY_POLL_MS - 10_000 - 1);
    expect(screen.queryByText(TEXTS.fr.paused)).toBeNull();
    await advance(1);
    expect(screen.getByText(TEXTS.fr.paused)).toBeVisible();
  });

  it("goes on after a rate limit while polling", async () => {
    read.mockResolvedValue(answer(["SMS", "SENT"]));
    await open();
    read.mockRejectedValueOnce(limited(10));
    await advance(DELIVERY_POLL_MS);
    expect(screen.getByText(TEXTS.fr.limited)).toBeVisible();
    expect(summary().textContent).toBe("1 envoyé");
    await advance(9_999);
    expectReads(2);
    await advance(1);
    expectReads(3);
    expect(screen.queryByText(TEXTS.fr.limited)).toBeNull();
    await advance(DELIVERY_POLL_MS);
    expectReads(4);
  });
});

it("never writes patient data to the console", async () => {
  const spies = CONSOLE.map((method) =>
    vi.spyOn(console, method).mockImplementation(() => {}),
  );
  read.mockResolvedValueOnce(
    answer(["SMS", "PENDING"], ["EMAIL", "DELIVERED"], ["SMS", "FAILED"]),
  );
  for (const error of [busy(1), down(), new ApiError(404, null, "No")]) {
    read.mockRejectedValueOnce(error);
  }
  await open();
  await click(TEXTS.fr.show);
  expect(screen.getByText("Patiente Secrète 1")).toBeVisible();
  await advance(DELIVERY_POLL_MS + 1_000);
  await click(TEXTS.fr.retry);
  expectReads(4);
  cleanup();
  read.mockResolvedValueOnce(
    raw({ items: [...answer(["SMS", "SENT"]).items, null] }),
  );
  await open();
  expect(screen.getByText(TEXTS.fr.invalid)).toBeVisible();
  const written = spies
    .flatMap(({ mock }) => mock.calls.flat())
    .map((value) =>
      value instanceof Error
        ? `${value.message} ${value.stack}`
        : typeof value === "object"
          ? JSON.stringify(value)
          : String(value),
    )
    .join("\n");
  for (const secret of ["Patiente Secrète", "4821", "exemple.test"]) {
    expect(written).not.toContain(secret);
  }
});

const offer = (id: number, status: OfferStatus = "PENDING"): SlotOfferDto => ({
  id,
  slotId: 7,
  waitlistEntryId: id,
  patientName: `Patient ${id}`,
  notifyChannel: "SMS",
  token: `token-${id}`,
  claimUrl: `/claim/token-${id}`,
  claimedAt: null,
  status,
  sentAt: NOW.toISOString(),
  expiresAt: "2026-12-29T18:00:00Z",
});

const offersView = (version = 0) => (
    <SlotOffers
      session={{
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
      }}
      slot={{
        id: 7,
        clinicId: 1,
        serviceId: 1,
        practitionerName: "Dre Lavoie",
        startsAt: "2026-12-29T19:00:00Z",
        endsAt: "2026-12-29T19:30:00Z",
        status: "OPEN",
      }}
      serviceName="Nettoyage"
      version={version}
      paused={false}
      onError={onError}
    />
);

async function openOffers() {
  renderInLanguage("fr", offersView());
  await advance(0);
}

it("is shown with the offers of the slot", async () => {
  read.mockResolvedValue(answer(["SMS", "DELIVERED"]));
  await openOffers();
  expect(read).toHaveBeenCalledExactlyOnceWith(7, expect.any(AbortSignal));
  expect(summary().textContent).toBe("1 livré");
});

describe("the offers of the slot", () => {
  const offers = vi.mocked(listSlotOffers);

  it.each([
    ["a new wave", [offer(1, "EXPIRED"), offer(2)]],
    ["another status", [offer(1, "EXPIRED")]],
  ])("start the tracking again when they change (%s)", async (_, changed) => {
    offers.mockResolvedValue([offer(1)]);
    read.mockResolvedValue(answer(["SMS", "DELIVERED"]));
    await openOffers();
    await advance(OFFER_POLL_MS * 3);
    // Everything was final.
    expectReads(1);

    offers.mockResolvedValue(changed);
    read.mockResolvedValue(answer(["SMS", "DELIVERED"], ["SMS", "PENDING"]));
    await advance(OFFER_POLL_MS);
    // A timer of 0 ms set while the fake clock moves is due 1 ms later.
    await advance(1);
    expectReads(2);
    expect(summary().textContent).toBe("1 livré · 1 en attente");
    await advance(DELIVERY_POLL_MS);
    expectReads(3);
  });

  it("wait for a Retry-After still pending when a version change rereads them", async () => {
    offers.mockResolvedValue([offer(1)]);
    read.mockResolvedValue(answer(["SMS", "DELIVERED"]));
    const { rerender } = render(offersView(), { wrapper: LanguageProvider });
    await advance(0);
    offers.mockRejectedValueOnce(limited(30));
    await advance(OFFER_POLL_MS);
    const held = offers.mock.calls.length;
    rerender(offersView(1));
    await advance(0);
    // Still inside the 30 seconds: the version change waits.
    await advance(29_000);
    expect(offers).toHaveBeenCalledTimes(held);
    await advance(1_000);
    expect(offers).toHaveBeenCalledTimes(held + 1);
  });

  it("change nothing when they are the same in another order", async () => {
    offers.mockResolvedValueOnce([offer(1), offer(2)]);
    offers.mockResolvedValue([offer(2), offer(1)]);
    read.mockResolvedValue(answer(["SMS", "DELIVERED"]));
    await openOffers();
    await advance(OFFER_POLL_MS * 2);
    expect(offers).toHaveBeenCalledTimes(3);
    expectReads(1);
  });

  it("change nothing when they cannot be read", async () => {
    offers.mockRejectedValue(down());
    read.mockResolvedValue(answer(["SMS", "DELIVERED"]));
    await openOffers();
    await advance(OFFER_POLL_MS * 2);
    expectReads(1);

    cleanup();
    offers.mockReset().mockResolvedValueOnce([offer(1)]);
    offers.mockRejectedValue(down());
    await openOffers();
    await advance(OFFER_POLL_MS * 2);
    expect(offers).toHaveBeenCalledTimes(3);
    expectReads(2);
  });
});
