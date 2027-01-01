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
import { renderInLanguage } from "@/test/renderInLanguage";
import { BUSY_TEXTS, SERVICE_BUSY_BODY } from "@/test/serviceBusy";
import type {
  DeliveryChannel,
  DeliveryItem,
  DeliveryStatus as Status,
  SlotDeliveriesResponse,
} from "@/types/api";
import { DeliveryStatus } from "./DeliveryStatus";
import type { MessageKey } from "./shared";
import { SlotOffers } from "./SlotOffers";
import { DELIVERY_POLL_LIMIT_MS, DELIVERY_POLL_MS } from "./useSlotDeliveries";

// The clock is stopped: time only passes with advance().
vi.mock("next/navigation", () => import("@/test/navigation"));
vi.mock("next/link", () => import("@/test/navigation"));
vi.mock("@/lib/api", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/api")>()),
  getSlotDeliveries: vi.fn(),
  listSlotOffers: vi.fn(),
}));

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
    failedHint: "Non livré. Contactez cette personne par un autre moyen.",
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
    failedHint: "Not delivered. Contact this person another way.",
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
        errorCode: status === "FAILED" ? "PROVIDER_30006" : null,
      }),
    ),
  };
}

const busy = (retryAfterSeconds: number | null = 2) =>
  new ApiError(503, "SERVICE_BUSY", SERVICE_BUSY_BODY.message, {
    retryAfterSeconds,
  });
const down = () => new ApiError(500, null, "Down");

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
    expect(document.documentElement.outerHTML).not.toContain("PROVIDER_30006");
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

    // Asking again is a new attempt, with its own automatic one.
    await click(text.retry);
    expectReads(3);
    await advance(DELIVERY_POLL_LIMIT_MS);
    expectReads(4);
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

  it("keeps the known deliveries when a later read fails", async () => {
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
    expect(screen.getByText(text.unavailable)).toBeVisible();
    expect(summary(lang).textContent).toBe(text.pending);
    expect(screen.getByText("Patiente Secrète 1")).toBeVisible();
    await advance(DELIVERY_POLL_LIMIT_MS);
    expectReads(3);
  });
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

  it("stops 2 minutes after the first successful read", async () => {
    read.mockRejectedValueOnce(busy(30));
    read.mockResolvedValue(answer(["SMS", "SENT"]));
    await open();
    await advance(30_000);
    expectReads(2);
    await advance(DELIVERY_POLL_LIMIT_MS - 1);
    // 23 more, from 5 to 115 seconds.
    expectReads(25);
    await advance(DELIVERY_POLL_LIMIT_MS);
    await setVisibility("hidden");
    await setVisibility("visible");
    expectReads(25);
  });

  it("counts the time spent hidden in the 2 minutes", async () => {
    read.mockResolvedValue(answer(["SMS", "SENT"]));
    await open();
    await setVisibility("hidden");
    await advance(DELIVERY_POLL_LIMIT_MS);
    await setVisibility("visible");
    await advance(DELIVERY_POLL_LIMIT_MS);
    expectReads(1);
  });

  it("does not start the 2 minutes again for a new version", async () => {
    read.mockResolvedValue(answer(["SMS", "SENT"]));
    const update = await openAlone();
    await advance(DELIVERY_POLL_LIMIT_MS);
    read.mockClear();
    await update("2");
    expectReads(1);
    await advance(DELIVERY_POLL_LIMIT_MS);
    expectReads(1);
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

it("is shown with the offers of the slot", async () => {
  read.mockResolvedValue(answer(["SMS", "DELIVERED"]));
  renderInLanguage(
    "fr",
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
      version={0}
      paused={false}
      onError={onError}
    />,
  );
  await advance(0);
  expect(read).toHaveBeenCalledExactlyOnceWith(7, expect.any(AbortSignal));
  expect(summary().textContent).toBe("1 livré");
});
