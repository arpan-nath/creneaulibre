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
  BUSY_TEXTS,
  SERVICE_BUSY_BODY,
} from "@/test/serviceBusy";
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
    clinicName: "Nom de la clinique",
    register: "Créer le compte",
    claimTitle: "Une place s’est libérée pour vous",
    serviceName: "Nom du service",
    duration: "Durée en minutes",
    addService: "Ajouter un service",
    cancelSlot: /^Annuler, /,
    cancelConfirm: "Annuler le rendez-vous",
    remove: "Retirer de la liste, Marie Roy",
    removeConfirm: "Confirmer le retrait",
    attest: "Confirmer le consentement, SMS, Marie Roy",
    attestConfirm: "Confirmer le consentement",
    clinicPhone: /^Téléphone de la clinique/,
    save: "Enregistrer",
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
    clinicName: "Clinic name",
    register: "Create account",
    claimTitle: "A slot has opened up for you",
    serviceName: "Service name",
    duration: "Duration in minutes",
    addService: "Add a service",
    cancelSlot: /^Cancel, /,
    cancelConfirm: "Cancel appointment",
    remove: "Remove from waitlist, Marie Roy",
    removeConfirm: "Confirm removal",
    attest: "Confirm consent, SMS, Marie Roy",
    attestConfirm: "Confirm consent",
    clinicPhone: /^Clinic phone/,
    save: "Save",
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

  describe("dashboard", () => {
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
      await expectActionBusy("form");
      // The service may exist: the list shows it before any new attempt.
      await waitFor(() => expect(count("GET /clinics/1/services")).toBe(2));
      expect(count("POST /clinics/1/services")).toBe(1);
    });

    it("on submission, with the plain message for the reading that follows", async () => {
      answers["POST /clinics/1/services"] = [BUSY];
      answers["GET /clinics/1/services"] = [ok([]), BUSY];
      open();
      await screen.findByRole("button", { name: text.addService });
      await type(text.serviceName, "Nettoyage");
      await type(text.duration, "30");
      await click(text.addService);
      await expectActionBusy("form");
      await expectBusy();
      expect(count("POST /clinics/1/services")).toBe(1);
    });

    it("when cancelling a slot", async () => {
      const now = Date.now();
      answers["GET /clinics/1/slots"] = [
        ok([
          {
            id: 5,
            clinicId: 1,
            serviceId: 1,
            practitionerName: "Dre Lavoie",
            startsAt: new Date(now).toISOString(),
            endsAt: new Date(now + 1_800_000).toISOString(),
            status: "BOOKED",
          },
        ]),
      ];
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
