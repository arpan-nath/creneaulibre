import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import DashboardLayout from "@/app/(site)/dashboard/layout";
import DashboardPage from "@/app/(site)/dashboard/page";
import LoginPage from "@/app/(site)/login/page";
import { refreshSession, signIn } from "@/lib/session";
import { visit } from "@/test/navigation";
import { renderInLanguage } from "@/test/renderInLanguage";
import {
  BUSY_ACTION_TEXTS,
  BUSY_PREVIEW_TEXTS,
  BUSY_TEXTS,
  SERVICE_BUSY_BODY,
} from "@/test/serviceBusy";
import type { SlotStatus } from "@/types/api";
import { AcceptInvitation } from "./AcceptInvitation";
import { ClaimOffer } from "./ClaimOffer";
import { PublicWaitlistForm } from "./PublicWaitlistForm";
import { Unsubscribe } from "./Unsubscribe";

// From the HTTP response to the screen: only fetch is replaced.
vi.mock("next/navigation", () => import("@/test/navigation"));
vi.mock("next/link", () => import("@/test/navigation"));

type Answer = { status: number; body: unknown };

const ok = (body: unknown): Answer => ({ status: 200, body });
const BUSY: Answer = { status: 503, body: SERVICE_BUSY_BODY };
/** Longer than the Retry-After of the answers, which is 2 seconds. */
const AFTER_DELAY = { timeout: 6_000 };
const UNAUTHORIZED: Answer = {
  status: 401,
  body: { code: "UNAUTHORIZED", message: "No" },
};

const ME = {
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
const ENTRY = {
  id: 7,
  clinicId: 1,
  serviceId: 1,
  patientName: "Marie Roy",
  patientEmail: null,
  patientPhone: "+15145550199",
  notifyChannel: "SMS",
  status: "WAITING",
  createdAt: "2026-12-20T15:00:00Z",
  smsStatus: "NO_CONSENT",
  emailStatus: "NOT_PROVIDED",
};
const IN_ONE_HOUR = new Date(Date.now() + 3_600_000).toISOString();

/** By "METHOD /path". The last answer is repeated. */
let answers: Record<string, Answer[]>;
let requests: string[];
const count = (request: string) =>
  requests.filter((sent) => sent === request).length;

beforeEach(async () => {
  answers = { "GET /auth/me": [UNAUTHORIZED] };
  requests = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (url: string, init: RequestInit) => {
      const path = url.replace(/^https?:\/\/[^/]+\/api/, "");
      const request = `${init.method} ${path}`;
      requests.push(request);
      const queue = answers[request];
      // Not part of the test: left without an answer.
      if (!queue) return new Promise<Response>(() => {});
      const { status, body } = queue.length > 1 ? queue.shift()! : queue[0];
      return new Response(JSON.stringify(body), {
        status,
        headers: status === 503 ? { "Retry-After": "2" } : {},
      });
    }),
  );
  await refreshSession();
  requests = [];
});

afterEach(() => vi.unstubAllGlobals());

const TEXTS = {
  fr: {
    retry: "Réessayer",
    unsubscribe: "Confirmer la désinscription",
    unsubscribed: "Vous êtes désinscrit des courriels de Clinique Test.",
    join: "M'inscrire à la liste d'attente",
    name: "Nom complet",
    email: "Courriel",
    password: "Mot de passe",
    confirmPassword: "Confirmer le mot de passe",
    accept: "Créer mon compte",
    accountCreated: "Votre compte est créé",
    login: "Se connecter",
    loginTab: "Connexion",
    registerTab: "Inscription",
    clinicName: "Nom de votre établissement",
    register: "Créer le compte",
    claimTitle: "Une place s’est libérée pour vous",
    serviceName: "Nom du service",
    duration: "Durée en minutes",
    addService: "Ajouter un service",
    cancelSlot: /^Annuler, /,
    cancelConfirm: "Annuler le rendez-vous",
    cancelAnyway: "Annuler le rendez-vous quand même",
    remove: "Retirer de la liste, Marie Roy",
    removeConfirm: "Confirmer le retrait",
    attest: "Confirmer le consentement, SMS, Marie Roy",
    attestConfirm: "Confirmer le consentement",
    clinicPhone: /^Téléphone de l'établissement/,
    save: "Enregistrer",
    editService: "Modifier, Nettoyage",
    addSlot: "Ajouter un créneau",
    practitioner: /^Praticien/,
    viewOffers: /^Voir les offres, /,
    offersEmpty: "Aucune offre pour ce créneau",
    connection: /Vérifiez votre connexion/,
  },
  en: {
    retry: "Try again",
    unsubscribe: "Confirm unsubscription",
    unsubscribed: "You are unsubscribed from emails from Clinique Test.",
    join: "Join the waitlist",
    name: "Full name",
    email: "Email",
    password: "Password",
    confirmPassword: "Confirm password",
    accept: "Create my account",
    accountCreated: "Your account has been created",
    login: "Sign in",
    loginTab: "Sign in",
    registerTab: "Sign up",
    clinicName: "Your business name",
    register: "Create account",
    claimTitle: "A slot has opened up for you",
    serviceName: "Service name",
    duration: "Duration in minutes",
    addService: "Add a service",
    cancelSlot: /^Cancel, /,
    cancelConfirm: "Cancel appointment",
    cancelAnyway: "Cancel slot anyway",
    remove: "Remove from waitlist, Marie Roy",
    removeConfirm: "Confirm removal",
    attest: "Confirm consent, SMS, Marie Roy",
    attestConfirm: "Confirm consent",
    clinicPhone: /^Business phone/,
    save: "Save",
    editService: "Edit, Nettoyage",
    addSlot: "Add slot",
    practitioner: /^Practitioner/,
    viewOffers: /^View offers, /,
    offersEmpty: "No offers for this slot",
    connection: /Check your connection/,
  },
} as const;

describe.each(["fr", "en"] as const)("503 SERVICE_BUSY (%s)", (lang) => {
  const text = TEXTS[lang];
  const click = async (name: string | RegExp) =>
    userEvent.click(await screen.findByRole("button", { name }));
  const type = (label: string | RegExp, value: string) =>
    userEvent.type(screen.getByLabelText(label), value);
  // A string matches the whole text: the plain message has no warning.
  const expectBusy = async () =>
    expect(await screen.findByText(BUSY_TEXTS[lang])).toBeVisible();
  const expectActionBusy = async (
    action: keyof (typeof BUSY_ACTION_TEXTS)["fr"],
  ) =>
    expect(
      await screen.findByText(BUSY_ACTION_TEXTS[lang][action]),
    ).toBeVisible();

  describe("Unsubscribe", () => {
    const PATH = "/public/unsubscribe/token";
    const READY = ok({ clinicName: "Clinique Test", emailUnsubscribed: false });

    it("on load, then loads on demand", async () => {
      answers[`GET ${PATH}`] = [BUSY, READY];
      renderInLanguage(lang, <Unsubscribe token="token" />);
      await expectBusy();
      expect(count(`GET ${PATH}`)).toBe(1);
      await click(text.retry);
      expect(
        await screen.findByRole("button", { name: text.unsubscribe }),
      ).toBeVisible();
    });

    it("on confirmation, then confirms on demand", async () => {
      answers[`GET ${PATH}`] = [READY];
      answers[`POST ${PATH}`] = [
        BUSY,
        ok({ clinicName: "Clinique Test", emailUnsubscribed: true }),
      ];
      renderInLanguage(lang, <Unsubscribe token="token" />);
      await click(text.unsubscribe);
      await expectBusy();
      expect(count(`POST ${PATH}`)).toBe(1);
      await click(text.retry);
      expect(await screen.findByText(text.unsubscribed)).toBeVisible();
    });
  });

  // The claim itself is in ClaimOffer.test.tsx.
  it("ClaimOffer: on load, then loads on demand", async () => {
    answers["GET /public/offers/token"] = [
      BUSY,
      ok({
        token: "token",
        status: "PENDING",
        expiresAt: IN_ONE_HOUR,
        clinicName: "Clinique Test",
        serviceName: "Nettoyage",
        practitionerName: "Dre Lavoie",
        startsAt: "2026-12-29T13:30:00Z",
        endsAt: "2026-12-29T14:30:00Z",
      }),
    ];
    renderInLanguage(lang, <ClaimOffer token="token" />);
    await expectBusy();
    await click(text.retry);
    expect(await screen.findByText(text.claimTitle)).toBeVisible();
  });

  describe("PublicWaitlistForm", () => {
    const PATH = "/public/clinics/clinique-test";
    const CLINIC = ok({
      clinicName: "Clinique Test",
      clinicSlug: "clinique-test",
      services: [{ id: 1, name: "Nettoyage", durationMinutes: 30 }],
    });

    it("on load, then loads on demand", async () => {
      answers[`GET ${PATH}`] = [BUSY, CLINIC];
      renderInLanguage(lang, <PublicWaitlistForm clinicSlug="clinique-test" />);
      await expectBusy();
      await click(text.retry);
      expect(
        await screen.findByRole("button", { name: text.join }),
      ).toBeVisible();
    });

    it("on submission, keeping what was typed", async () => {
      answers[`GET ${PATH}`] = [CLINIC];
      answers[`POST ${PATH}/waitlist`] = [BUSY];
      renderInLanguage(lang, <PublicWaitlistForm clinicSlug="clinique-test" />);
      await screen.findByRole("button", { name: text.join });
      await type(text.name, "Marie Roy");
      await userEvent.type(
        screen.getByRole("textbox", { name: text.email }),
        "marie@example.com",
      );
      await userEvent.click(screen.getByRole("checkbox"));
      await click(text.join);
      await expectBusy();
      expect(screen.getByLabelText(text.name)).toHaveValue("Marie Roy");
      expect(screen.getByRole("button", { name: text.join })).toBeEnabled();
      expect(count(`POST ${PATH}/waitlist`)).toBe(1);
    });
  });

  describe("AcceptInvitation", () => {
    const PATH = "/public/invitations/token";
    const INVITATION = ok({
      clinicName: "Clinique Test",
      email: "staff@example.com",
      role: "STAFF",
      status: "PENDING",
      expiresAt: IN_ONE_HOUR,
    });
    const accept = async () => {
      await screen.findByRole("button", { name: text.accept });
      await type(text.password, "motdepasse123");
      await type(text.confirmPassword, "motdepasse123");
      await click(text.accept);
    };

    it("on load, then loads on demand", async () => {
      answers[`GET ${PATH}`] = [BUSY, INVITATION];
      renderInLanguage(lang, <AcceptInvitation token="token" />);
      await expectBusy();
      await click(text.retry);
      expect(
        await screen.findByRole("button", { name: text.accept }),
      ).toBeVisible();
    });

    it("on submission, in the form", async () => {
      answers[`GET ${PATH}`] = [INVITATION];
      answers[`POST ${PATH}/accept`] = [BUSY];
      renderInLanguage(lang, <AcceptInvitation token="token" />);
      await accept();
      await expectBusy();
      expect(screen.getByRole("button", { name: text.accept })).toBeEnabled();
      expect(count(`POST ${PATH}/accept`)).toBe(1);
    });

    it("when opening the session, without hiding that the account exists", async () => {
      answers[`GET ${PATH}`] = [INVITATION];
      answers[`POST ${PATH}/accept`] = [ok(ME)];
      answers["GET /auth/me"] = [BUSY];
      renderInLanguage(lang, <AcceptInvitation token="token" />);
      await accept();
      await expectBusy();
      expect(
        screen.getByRole("heading", { name: text.accountCreated }),
      ).toBeVisible();
    });
  });

  describe("AuthForm", () => {
    const signInWith = async (button: string) => {
      await type(text.email, "test@example.com");
      await type(text.password, "motdepasse123");
      await click(button);
    };

    it("when signing in", async () => {
      answers["POST /auth/login"] = [BUSY];
      visit("/login");
      renderInLanguage(lang, <LoginPage />);
      await signInWith(text.login);
      await expectBusy();
      expect(count("POST /auth/login")).toBe(1);
    });

    it("when signing up", async () => {
      answers["POST /auth/register"] = [BUSY];
      visit("/login?mode=register");
      renderInLanguage(lang, <LoginPage />);
      await type(text.clinicName, "Clinique Test");
      await signInWith(text.register);
      await expectBusy();
      expect(count("POST /auth/register")).toBe(1);
    });

    it("when opening the session", async () => {
      answers["POST /auth/login"] = [ok(ME)];
      answers["GET /auth/me"] = [BUSY];
      visit("/login");
      renderInLanguage(lang, <LoginPage />);
      await signInWith(text.login);
      await expectBusy();
    });
  });

  describe("RequireSession", () => {
    const openDashboard = async () => {
      await refreshSession();
      visit("/dashboard");
      renderInLanguage(lang, <DashboardPage />);
    };

    it("on load, without blaming the connection, then loads on demand", async () => {
      answers["GET /auth/me"] = [BUSY, ok(ME)];
      await openDashboard();
      await expectBusy();
      expect(screen.queryByText(text.connection)).toBeNull();
      await click(text.retry);
      await waitFor(() =>
        expect(screen.queryByText(BUSY_TEXTS[lang])).toBeNull(),
      );
      expect(screen.queryByRole("button", { name: text.retry })).toBeNull();
      expect(count("GET /clinics/1/slots")).toBe(1);
    });

    it("keeps the message about the connection for the other failures", async () => {
      answers["GET /auth/me"] = [{ status: 500, body: {} }];
      await openDashboard();
      expect(await screen.findByText(text.connection)).toBeVisible();
      expect(screen.queryByText(BUSY_TEXTS[lang])).toBeNull();
    });
  });

  describe("dashboard", () => {
    const slot = (status: SlotStatus) => ({
      id: 5,
      clinicId: 1,
      serviceId: 1,
      practitionerName: "Dre Lavoie",
      startsAt: new Date().toISOString(),
      endsAt: new Date(Date.now() + 1_800_000).toISOString(),
      status,
    });

    beforeEach(async () => {
      answers["GET /auth/me"] = [ok(ME)];
      answers["GET /clinics/1/services"] = [ok([])];
      answers["GET /clinics/1/slots"] = [ok([])];
      answers["GET /clinics/1/waitlist"] = [ok([])];
      await signIn();
      visit("/dashboard?tab=services");
    });
    const open = () =>
      renderInLanguage(
        lang,
        <DashboardLayout>
          <DashboardPage />
        </DashboardLayout>,
      );

    it("on load, then loads on demand", async () => {
      answers["GET /clinics/1/slots"] = [BUSY, ok([])];
      open();
      await expectBusy();
      await click(text.retry);
      expect(
        await screen.findByRole("button", { name: text.addService }),
      ).toBeVisible();
      expect(screen.queryByText(BUSY_TEXTS[lang])).toBeNull();
    });

    it("on submission, reading the lists again but never sending twice", async () => {
      answers["POST /clinics/1/services"] = [BUSY];
      open();
      await screen.findByRole("button", { name: text.addService });
      await type(text.serviceName, "Nettoyage");
      await type(text.duration, "30");
      await click(text.addService);
      await expectActionBusy("create");
      // The service may exist: the list shows it before any new attempt, once
      // the 2 seconds asked by the API have passed.
      expect(count("GET /clinics/1/services")).toBe(1);
      await waitFor(
        () => expect(count("GET /clinics/1/services")).toBe(2),
        AFTER_DELAY,
      );
      expect(count("POST /clinics/1/services")).toBe(1);
    }, 15_000);

    it("on submission, with the plain message for the reading that follows", async () => {
      answers["POST /clinics/1/services"] = [BUSY];
      answers["GET /clinics/1/services"] = [ok([]), BUSY];
      open();
      await screen.findByRole("button", { name: text.addService });
      await type(text.serviceName, "Nettoyage");
      await type(text.duration, "30");
      await click(text.addService);
      await expectActionBusy("create");
      expect(
        await screen.findByText(BUSY_TEXTS[lang], undefined, AFTER_DELAY),
      ).toBeVisible();
      expect(count("POST /clinics/1/services")).toBe(1);
    }, 15_000);

    it("when editing a service, without the mention of a duplicate", async () => {
      answers["GET /clinics/1/services"] = [
        ok([{ id: 1, clinicId: 1, name: "Nettoyage", durationMinutes: 30 }]),
      ];
      answers["PUT /clinics/1/services/1"] = [BUSY];
      open();
      await click(text.editService);
      const form = screen
        .getByDisplayValue("Nettoyage")
        .closest("form") as HTMLElement;
      await userEvent.click(
        within(form).getByRole("button", { name: text.save }),
      );
      await expectActionBusy("edit");
      expect(screen.queryByText(BUSY_ACTION_TEXTS[lang].create)).toBeNull();
      expect(count("PUT /clinics/1/services/1")).toBe(1);
    });

    it("when adding a slot", async () => {
      answers["GET /clinics/1/services"] = [
        ok([{ id: 1, clinicId: 1, name: "Nettoyage", durationMinutes: 30 }]),
      ];
      answers["POST /clinics/1/slots"] = [BUSY];
      visit("/dashboard");
      open();
      await click(text.addSlot);
      await userEvent.selectOptions(
        screen.getByRole("combobox", { name: "Service" }),
        "Nettoyage",
      );
      await type(text.practitioner, "Dre Lavoie");
      await userEvent.type(
        screen.getByLabelText(text.practitioner),
        "{Enter}",
      );
      await expectActionBusy("create");
      expect(count("POST /clinics/1/slots")).toBe(1);
    });

    it("when reading the preview of a cancellation, saying that only it is unavailable", async () => {
      answers["GET /clinics/1/slots"] = [ok([slot("BOOKED")])];
      answers["GET /clinics/1/slots/5/cancel-preview"] = [
        BUSY,
        ok({
          slotId: 5,
          serviceId: 1,
          serviceName: "Nettoyage",
          waveSize: 3,
          totalEligible: 0,
          recipients: [],
        }),
      ];
      visit("/dashboard");
      open();
      await click(text.cancelSlot);
      expect(
        await screen.findByText(BUSY_PREVIEW_TEXTS[lang]),
      ).toBeVisible();
      expect(screen.queryByText(BUSY_TEXTS[lang])).toBeNull();
      // Nothing was changed: the lists are not read again.
      expect(count("GET /clinics/1/slots")).toBe(1);
      await click(text.retry);
      expect(
        await screen.findByRole("button", { name: text.cancelConfirm }),
      ).toBeVisible();
      expect(screen.queryByText(BUSY_PREVIEW_TEXTS[lang])).toBeNull();
    });

    it("when reading the preview of a cancellation, which can go on without it", async () => {
      answers["GET /clinics/1/slots"] = [ok([slot("BOOKED")])];
      answers["GET /clinics/1/slots/5/cancel-preview"] = [BUSY];
      answers["POST /clinics/1/slots/5/cancel"] = [
        ok({ slot: slot("OPEN"), offersSent: 0 }),
      ];
      visit("/dashboard");
      open();
      await click(text.cancelSlot);
      await screen.findByText(BUSY_PREVIEW_TEXTS[lang]);
      await click(text.cancelAnyway);
      await waitFor(() =>
        expect(count("POST /clinics/1/slots/5/cancel")).toBe(1),
      );
    });

    it("when reading the offers of a slot, with the plain message", async () => {
      answers["GET /clinics/1/slots"] = [ok([slot("EXPIRED")])];
      answers["GET /clinics/1/slots/5/offers"] = [BUSY, ok([])];
      visit("/dashboard");
      open();
      await click(text.viewOffers);
      await expectBusy();
      expect(count("GET /clinics/1/slots")).toBe(1);
      await click(text.retry);
      expect(await screen.findByText(text.offersEmpty)).toBeVisible();
      expect(screen.queryByText(BUSY_TEXTS[lang])).toBeNull();
    });

    it("when cancelling a slot", async () => {
      answers["GET /clinics/1/slots"] = [ok([slot("BOOKED")])];
      answers["GET /clinics/1/slots/5/cancel-preview"] = [
        ok({
          slotId: 5,
          serviceId: 1,
          serviceName: "Nettoyage",
          waveSize: 3,
          totalEligible: 0,
          recipients: [],
        }),
      ];
      answers["POST /clinics/1/slots/5/cancel"] = [BUSY];
      visit("/dashboard");
      open();
      await click(text.cancelSlot);
      await click(text.cancelConfirm);
      await expectActionBusy("slot");
      expect(count("POST /clinics/1/slots/5/cancel")).toBe(1);
    });

    it("when removing a patient", async () => {
      answers["GET /clinics/1/waitlist"] = [ok([ENTRY])];
      answers["POST /clinics/1/waitlist/7/cancel"] = [BUSY];
      visit("/dashboard?tab=waitlist");
      open();
      await click(text.remove);
      await click(text.removeConfirm);
      await expectActionBusy("patient");
      expect(count("POST /clinics/1/waitlist/7/cancel")).toBe(1);
    });

    it("when confirming a consent", async () => {
      answers["GET /clinics/1/waitlist"] = [ok([ENTRY])];
      answers["POST /clinics/1/waitlist/7/consent"] = [BUSY];
      visit("/dashboard?tab=waitlist");
      open();
      await click(text.attest);
      const group = screen.getByRole("group", { name: text.attest });
      await userEvent.click(within(group).getByRole("checkbox"));
      await click(text.attestConfirm);
      await expectActionBusy("patient");
      expect(count("POST /clinics/1/waitlist/7/consent")).toBe(1);
    });

    it("when saving the contact details", async () => {
      answers["PATCH /clinics/1/contact"] = [BUSY];
      open();
      await screen.findByRole("button", { name: text.save });
      await type(text.clinicPhone, "514-555-0123");
      await click(text.save);
      await expectActionBusy("contact");
      expect(count("PATCH /clinics/1/contact")).toBe(1);
    });
  });
});
