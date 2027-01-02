import { cleanup, fireEvent, screen, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { Lang } from "@/i18n/dictionaries";
import { getSlotDeliveries, listSlotOffers } from "@/lib/api";
import type { Session } from "@/lib/session";
import { renderInLanguage } from "@/test/renderInLanguage";
import type { SlotOfferDto, WaitlistEntryDto } from "@/types/api";
import { PrivacyContent } from "../legal/PrivacyContent";
import { toMessageKey } from "./shared";
import { DeliveryStatus } from "./DeliveryStatus";
import { SlotOffers } from "./SlotOffers";
import { WaitlistPanel } from "./WaitlistPanel";

vi.mock("next/navigation", () => import("@/test/navigation"));
vi.mock("next/link", () => import("@/test/navigation"));
vi.mock("@/lib/api", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/api")>()),
  getMe: vi.fn(() => new Promise(() => {})),
  getSlotDeliveries: vi.fn(),
  listSlotOffers: vi.fn(),
}));

const SESSION: Session = {
  clinicId: 1,
  clinicSlug: "clinique-test",
  clinicName: "Clinique Test",
  email: "test@example.com",
  role: "OWNER",
  adminAccount: false,
  subscriptionPlan: "SOLO",
  subscriptionStatus: "ACTIVE",
  trialEndsAt: null,
  address: null,
  phone: null,
};

const NAMED: WaitlistEntryDto = {
  id: 1,
  clinicId: 1,
  serviceId: 1,
  patientName: "Marie Roy",
  patientEmail: "marie@example.com",
  patientPhone: "+15145550199",
  notifyChannel: "BOTH",
  status: "WAITING",
  createdAt: "2026-12-20T15:00:00Z",
  smsStatus: "OK",
  emailStatus: "OK",
};

const REMOVED: WaitlistEntryDto = {
  ...NAMED,
  id: 2,
  patientName: "",
  patientEmail: null,
  patientPhone: null,
  status: "CANCELLED",
  smsStatus: "NOT_PROVIDED",
  emailStatus: "NOT_PROVIDED",
};

const offer = (id: number, patientName: string): SlotOfferDto => ({
  id,
  slotId: 7,
  waitlistEntryId: id,
  patientName,
  notifyChannel: "SMS",
  token: "token-" + id,
  claimUrl: "/claim/token-" + id,
  status: "EXPIRED",
  sentAt: "2026-12-29T15:00:00Z",
  expiresAt: "2026-12-29T16:00:00Z",
  claimedAt: null,
});

beforeEach(() => {
  vi.mocked(getSlotDeliveries).mockResolvedValue({
    summary: { pending: 0, sent: 0, delivered: 0, failed: 0 },
    items: [],
  });
});
afterEach(cleanup);

describe.each([
  { lang: "fr" as Lang, label: "Personne retirée" },
  { lang: "en" as Lang, label: "Removed person" },
])("removed person ($lang)", ({ lang, label }) => {
  it("labels a removed waitlist entry and keeps other names", () => {
    renderInLanguage(
      lang,
      <WaitlistPanel
        session={SESSION}
        services={[
          { id: 1, clinicId: 1, name: "Nettoyage", durationMinutes: 30 },
        ]}
        entries={[NAMED, REMOVED, { ...NAMED, id: 3, patientName: "Luc Gagnon", status: "CANCELLED" }]}
        onError={toMessageKey}
        onSaved={vi.fn()}
        onRefresh={vi.fn()}
      />,
    );
    fireEvent.click(document.querySelector("details > summary")!);
    const removed = screen.getByText(label);
    expect(removed.tagName).toBe("P");
    expect(removed).toBeVisible();
    expect(removed).toHaveClass("text-stone-600");
    expect(removed).not.toHaveClass("font-semibold");
    const item = removed.closest("li")!;
    expect(item).not.toHaveTextContent("marie@example.com");
    expect(item).not.toHaveTextContent("+15145550199");
    expect(within(item).queryByRole("button")).toBeNull();
    expect(screen.getByText("Marie Roy")).toHaveClass("font-semibold");
    // Entries removed before erasure was introduced keep their stored name.
    expect(screen.getByText("Luc Gagnon")).toHaveClass("font-semibold");
    expect(screen.getAllByText(label)).toHaveLength(1);
  });

  it("labels a removed person among slot offers and keeps other names", async () => {
    vi.mocked(listSlotOffers).mockResolvedValue([
      offer(1, "Marie Roy"),
      offer(2, ""),
    ]);
    renderInLanguage(
      lang,
      <SlotOffers
        session={SESSION}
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
        paused
        onError={toMessageKey}
      />,
    );
    const removed = await screen.findByText(label);
    expect(removed.tagName).toBe("P");
    expect(removed).toBeVisible();
    expect(removed).toHaveClass("text-stone-600");
    expect(removed).not.toHaveClass("font-semibold");
    expect(screen.getByText("Marie Roy")).toHaveClass("font-semibold");
    expect(screen.getAllByText(label)).toHaveLength(1);
  });

  it("labels a removed delivery recipient and keeps other names", async () => {
    vi.mocked(getSlotDeliveries).mockResolvedValue({
      summary: { pending: 0, sent: 0, delivered: 1, failed: 0 },
      items: [
        {
          id: 1,
          channel: "SMS",
          recipient: { displayName: "", maskedContact: "" },
          status: "CANCELLED",
          updatedAt: "2026-12-29T15:00:00Z",
        },
        {
          id: 2,
          channel: "EMAIL",
          recipient: {
            displayName: "Marie Roy",
            maskedContact: "m•••@exemple.test",
          },
          status: "DELIVERED",
          updatedAt: "2026-12-29T15:00:00Z",
        },
      ],
    });
    renderInLanguage(
      lang,
      <DeliveryStatus slotId={7} version="1" paused onError={toMessageKey} />,
    );
    fireEvent.click(
      await screen.findByRole("button", {
        name: lang === "fr" ? "Voir le détail" : "Show details",
      }),
    );
    const removed = await screen.findByText(label);
    expect(removed).toBeVisible();
    expect(removed).toHaveClass("font-normal", "text-stone-600");
    expect(removed.closest("li")).not.toHaveTextContent("m•••@exemple.test");
    const named = screen.getByText("Marie Roy");
    expect(named).toBeVisible();
    expect(named.parentElement).toHaveClass("font-semibold");
    expect(screen.getAllByText(label)).toHaveLength(1);
  });

  it.each([
    { erased: true, entry: REMOVED },
    { erased: false, entry: NAMED },
  ])("shows the notification channel only for a normal entry (erased: $erased)", ({ erased, entry }) => {
    renderInLanguage(
      lang,
      <WaitlistPanel
        session={SESSION}
        services={[
          { id: 1, clinicId: 1, name: "Nettoyage", durationMinutes: 30 },
        ]}
        entries={[entry]}
        onError={toMessageKey}
        onSaved={vi.fn()}
        onRefresh={vi.fn()}
      />,
    );
    if (erased) {
      fireEvent.click(document.querySelector("details > summary")!);
    }
    const name = screen.getByText(erased ? label : NAMED.patientName);
    expect(name).toBeVisible();
    const item = name.closest("li")!;
    const channelPattern =
      lang === "fr"
        ? /Prévenir\s+par\s*:\s*Courriel et SMS/
        : /Notify by:\s*Email and text message/;
    const prefix = lang === "fr" ? /Prévenir\s+par/ : /Notify by/;
    if (erased) {
      expect(item.textContent).not.toMatch(prefix);
    } else {
      expect(item.textContent).toMatch(channelPattern);
    }
  });

  const retainedEntries: { kind: string; entry: WaitlistEntryDto }[] = [
    {
      kind: "cancelled but not erased",
      entry: { ...NAMED, status: "CANCELLED" },
    },
    {
      kind: "NOT_PROVIDED with contact details",
      entry: {
        ...NAMED,
        status: "WAITING",
        smsStatus: "NOT_PROVIDED",
        emailStatus: "NOT_PROVIDED",
      },
    },
  ];

  it.each(retainedEntries)(
    "shows the notification channel when $kind",
    ({ entry }) => {
      renderInLanguage(
        lang,
        <WaitlistPanel
          session={SESSION}
          services={[
            { id: 1, clinicId: 1, name: "Nettoyage", durationMinutes: 30 },
          ]}
          entries={[entry]}
          onError={toMessageKey}
          onSaved={vi.fn()}
          onRefresh={vi.fn()}
        />,
      );
      if (entry.status === "CANCELLED") {
        fireEvent.click(document.querySelector("details > summary")!);
      }
      const name = screen.getByText(NAMED.patientName);
      expect(name).toBeVisible();
      const item = within(name.closest("li")!);
      expect(item.getByText(NAMED.patientEmail!)).toBeVisible();
      expect(item.getByText(NAMED.patientPhone!)).toBeVisible();
      expect(
        item.getByText(
          lang === "fr"
            ? /^Prévenir par : Courriel et SMS$/
            : "Notify by: Email and text message",
        ),
      ).toBeVisible();
    },
  );

  it("explains on the privacy page that removed details are erased", () => {
    renderInLanguage(lang, <PrivacyContent />);
    const expected =
      lang === "fr"
        ? "Lorsqu'un établissement retire une personne de sa liste d'attente, son nom, son courriel et son numéro de téléphone sont effacés. Si la personne a demandé à ne plus recevoir de messages (STOP ou désabonnement), nous conservons uniquement une empreinte cryptographique non réversible de son numéro ou de son courriel, qui sert seulement à respecter ce refus."
        : "When a business removes a person from its waitlist, their name, email address and phone number are erased. If the person asked to stop receiving messages (STOP or unsubscribe), we keep only a one-way cryptographic fingerprint of their number or email address, used solely to honour that request.";
    expect(
      screen.getByRole("article").textContent,
    ).toContain(expected);
    expect(screen.getByRole("article").textContent).not.toContain(
      lang === "fr" ? "ses renseignements restent enregistrés" : "the person's information remains stored",
    );
  });
});
