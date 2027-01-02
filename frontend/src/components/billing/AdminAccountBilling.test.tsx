import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { dictionaries, type Lang } from "@/i18n/dictionaries";
import { LanguageProvider, useLanguage } from "@/i18n/LanguageProvider";
import { getBilling, getMe } from "@/lib/api";
import { signIn, signOut } from "@/lib/session";
import { isAdminAccount, useVisibleTrialDaysLeft } from "@/lib/subscription";
import { visit } from "@/test/navigation";
import type {
  BillingApiResponse,
  BillingStatusDto,
  MeApiResponse,
  MeResponse,
  SubscriptionStatus,
} from "@/types/api";
import { Dashboard } from "../dashboard/Dashboard";
import { RoiBanner } from "../dashboard/KpiCards";
import { SubscriptionAlert } from "../dashboard/SubscriptionAlert";
import { Billing } from "./Billing";

vi.mock("next/navigation", () => import("@/test/navigation"));
vi.mock("next/link", () => import("@/test/navigation"));

const DAY = 24 * 60 * 60 * 1000;
let me: MeResponse;
let billing: BillingStatusDto;
type Legacy = "current" | "missing" | "null";
let legacyMe: Legacy = "current";
let legacyBilling: Legacy = "current";

function legacyMeBody(): MeApiResponse {
  if (legacyMe === "null") return { ...me, adminAccount: null };
  if (legacyMe === "missing") {
    const { adminAccount, ...rest } = me;
    void adminAccount;
    return rest;
  }
  return me;
}

function legacyBillingBody(): BillingApiResponse {
  if (legacyBilling === "null") return { ...billing, adminAccount: null };
  if (legacyBilling === "missing") {
    const { adminAccount, ...rest } = billing;
    void adminAccount;
    return rest;
  }
  return billing;
}
let checkoutAnswer: { status: number; body: unknown };
let checkoutCalls: unknown[];

function account(
  adminAccount: boolean,
  status: SubscriptionStatus = "TRIALING",
  days = 5,
): void {
  const trialEndsAt = new Date(Date.now() + days * DAY - DAY / 2 * Math.sign(days)).toISOString();
  me = {
    clinicId: 1,
    clinicSlug: "clinique-fictive",
    clinicName: "Clinique Fictive",
    email: "test@example.com",
    role: "OWNER",
    subscriptionPlan: status === "TRIALING" ? "TRIAL" : "SOLO",
    subscriptionStatus: status,
    trialEndsAt,
    address: null,
    phone: null,
    adminAccount,
  };
  billing = {
    plan: me.subscriptionPlan,
    status,
    trialEndsAt,
    currentPeriodEnd: status === "TRIALING" ? null : new Date(Date.now() + 20 * DAY).toISOString(),
    stripeConfigured: true,
    hasCustomer: status !== "TRIALING",
    activeWaitlistCount: 4,
    filledSlotsThisMonth: 3,
    savedRevenueCentsThisMonth: 24000,
    adminAccount,
  };
}

function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

beforeEach(() => {
  account(false);
  legacyMe = "current";
  legacyBilling = "current";
  checkoutAnswer = { status: 500, body: { code: "ERROR", message: "Failure" } };
  checkoutCalls = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const path = new URL(String(input)).pathname;
      if (path.endsWith("/auth/me")) return json(legacyMeBody());
      if (path.endsWith("/auth/logout")) return new Response(null, { status: 204 });
      if (path === "/api/clinics/1/billing") return json(legacyBillingBody());
      if (path === "/api/clinics/1/billing/checkout") {
        checkoutCalls.push(JSON.parse(String(init?.body)));
        return json(checkoutAnswer.body, checkoutAnswer.status);
      }
      return json([]);
    }),
  );
});

afterEach(async () => {
  await signOut();
  vi.unstubAllGlobals();
});

function chooseLanguage(lang: Lang) {
  function Choose() {
    const { lang: current, setLang } = useLanguage();
    return (
      <button
        type="button"
        hidden={current === lang}
        onClick={() => setLang(lang)}
      >
        choose-language
      </button>
    );
  }
  return Choose;
}

function show(lang: Lang, ui: React.ReactNode) {
  const Choose = chooseLanguage(lang);
  render(
    <LanguageProvider>
      <Choose />
      {ui}
    </LanguageProvider>,
  );
  const button = screen.queryByRole("button", { name: "choose-language" });
  if (button) fireEvent.click(button);
}

async function showBilling(lang: Lang, url = "/dashboard/billing") {
  visit(url);
  await signIn();
  show(lang, <Billing />);
  await waitFor(() =>
    expect(screen.getByText(dictionaries[lang].billing.roiTitle)).toBeVisible(),
  );
}

const expected = {
  fr: {
    title: "Compte administrateur — aucun abonnement requis",
    text: "Toutes les fonctionnalités restent actives, sans essai ni facturation.",
    days: "Il reste 5 jours à votre essai gratuit.",
    one: "Il reste 1 jour à votre essai gratuit.",
    conflict: "Message du serveur : ce compte est administrateur.",
  },
  en: {
    title: "Administrator account — no subscription required",
    text: "All features stay on, with no trial or billing.",
    days: "5 days left in your free trial.",
    one: "1 day left in your free trial.",
    conflict: "Server message: this is an administrator account.",
  },
} as const;

const states = [
  ["TRIALING", 5],
  ["TRIALING", -5],
  ["ACTIVE", 5],
  ["PAST_DUE", 5],
  ["CANCELED", 5],
] as const;

describe.each(["fr", "en"] as const)("admin account billing (%s)", (lang) => {
  const t = dictionaries[lang];
  const b = t.billing;
  const e = expected[lang];

  describe("administrator", () => {
    it.each(states)(
      "replaces billing status and checkout when stored status is %s (%i days)",
      async (status, days) => {
        account(true, status, days);
        billing.hasCustomer = false;
        billing.stripeConfigured = false;
        await showBilling(lang, "/dashboard/billing?checkout=cancel");

        expect(screen.getByRole("heading", { name: e.title })).toBeVisible();
        expect(screen.getByText(e.text)).toBeVisible();
        expect(screen.queryByRole("heading", { name: b.statusTitle })).toBeNull();
        expect(screen.queryByRole("heading", { name: b.plansTitle })).toBeNull();
        expect(screen.queryByText(b.currentPlan)).toBeNull();
        expect(screen.queryByText(b.trialEnd)).toBeNull();
        expect(screen.queryByText(b.periodEnd)).toBeNull();
        expect(screen.queryByText(b.notConfigured)).toBeNull();
        expect(screen.queryByText(b.checkoutCancel)).toBeNull();
        expect(screen.queryByText(b.subscribe)).toBeNull();

        const content = document.body.textContent ?? "";
        const rest = content.replace(e.title, "");
        expect(rest).not.toMatch(
          lang === "fr"
            ? /jours? (à votre|d.essai)|votre essai gratuit|abonnement (actif est )?requis|essai gratuit/i
            : /days? left in your free trial|subscription required|free trial/i,
        );
        // Business results are still displayed.
        expect(screen.getByText(b.savedRevenue)).toBeVisible();
        expect(screen.getByText(b.filledSlots)).toBeVisible();
        expect(screen.getByText(b.activeWaitlist)).toBeVisible();
      },
    );

    it("shows the same account to staff", async () => {
      account(true);
      me.role = "STAFF";
      billing.hasCustomer = true;
      await showBilling(lang);
      expect(screen.getByRole("heading", { name: e.title })).toBeVisible();
      expect(screen.queryByRole("button", { name: b.manage })).toBeNull();
    });

    it("keeps the portal for an existing subscription", async () => {
      account(true, "ACTIVE");
      await showBilling(lang);
      expect(screen.getByRole("button", { name: b.manage })).toBeEnabled();
      expect(screen.queryByRole("heading", { name: b.plansTitle })).toBeNull();
    });

    it.each(states)(
      "hides subscription alerts for %s (%i days), even after a 402",
      (status, days) => {
        account(true, status, days);
        show(
          lang,
          <>
            <SubscriptionAlert session={me} paymentRequired />
            <RoiBanner clinicId={1} epoch={1} version={0} />
            <TrialProbe />
          </>,
        );
        expect(screen.getByTestId("trial-probe")).toHaveTextContent("none");
        const alert = screen.getAllByRole("alert")[0];
        expect(alert).toBeEmptyDOMElement();
        expect(
          screen.queryByRole("link", { name: t.dashboard.subscriptionLink }),
        ).toBeNull();
        expect(isAdminAccount(me)).toBe(true);
        expect(isAdminAccount(billing)).toBe(true);
      },
    );

    it.each(["SOLO", "CLINIC"] as const)(
      "shows the translated message and blocks checkout when %s answers 409 ADMIN_ACCOUNT",
      async (plan) => {
        account(false);
        const serverMessage = "Ce compte administrateur n'a pas besoin d'abonnement.";
        const displayed =
          lang === "fr"
            ? "Ce compte administrateur n'a pas besoin d'abonnement."
            : "This administrator account doesn't need a subscription.";
        const redirect = vi.fn();
        const originalLocation = window.location;
        checkoutAnswer = {
          status: 409,
          body: {
            code: "ADMIN_ACCOUNT",
            message: serverMessage,
            checkoutUrl: "https://checkout.stripe.com/c/pay/fictitious",
          },
        };
        await showBilling(lang);
        const fakeLocation = {
          href: originalLocation.href,
          origin: originalLocation.origin,
          pathname: originalLocation.pathname,
          search: originalLocation.search,
          hash: originalLocation.hash,
          assign: redirect,
          replace: redirect,
        };
        Object.defineProperty(fakeLocation, "href", {
          get: () => originalLocation.href,
          set: (value: string) => redirect(value),
        });
        vi.stubGlobal("location", fakeLocation);
        const name = plan === "SOLO" ? b.planSolo : b.planClinic;
        fireEvent.click(
          screen.getByRole("button", { name: b.subscribe + ", " + name }),
        );
        expect(await screen.findByText(displayed)).toBeVisible();
        expect(redirect).not.toHaveBeenCalled();
        if (lang === "en") expect(screen.queryByText(serverMessage)).toBeNull();
        expect(screen.queryByText(b.errorGeneric)).toBeNull();
        expect(checkoutCalls).toEqual([{ plan }]);
        expect(redirect).not.toHaveBeenCalled();
        expect(window.location.href).toBe(originalLocation.href);

        for (const planName of [b.planSolo, b.planClinic]) {
          const button = screen.getByRole("button", {
            name: b.subscribe + ", " + planName,
          });
          expect(button).toBeDisabled();
          fireEvent.click(button);
        }
        await act(async () => {
          await new Promise((resolve) => setTimeout(resolve, 20));
        });
        expect(checkoutCalls).toEqual([{ plan }]);
        expect(redirect).not.toHaveBeenCalled();
      },
    );
  });

  describe("normal clinic", () => {
    it.each([
      [5, e.days],
      [1, e.one],
    ] as const)("shows the trial with %i day(s) and checkout buttons", async (days, text) => {
      account(false, "TRIALING", days);
      await showBilling(lang);
      const status = screen.getByRole("region", { name: b.statusTitle });
      expect(within(status).getByText(b.statusTrialing)).toBeVisible();
      expect(within(status).getByText(text)).toBeVisible();
      expect(within(status).getByText(b.planTrial)).toBeVisible();
      expect(within(status).getByText(b.trialEnd)).toBeVisible();
      expect(screen.queryByText(e.title)).toBeNull();
      expect(screen.queryByText(e.text)).toBeNull();
      const solo = screen.getByRole("button", {
        name: b.subscribe + ", " + b.planSolo,
      });
      expect(solo).toBeEnabled();
      expect(
        screen.getByRole("button", { name: b.subscribe + ", " + b.planClinic }),
      ).toBeEnabled();

      fireEvent.click(solo);
      expect(await screen.findByText(b.errorGeneric)).toBeVisible();
      expect(checkoutCalls).toEqual([{ plan: "SOLO" }]);
    });

    it("still shows an expired trial", async () => {
      account(false, "TRIALING", -5);
      billing.stripeConfigured = false;
      await showBilling(lang, "/dashboard/billing?checkout=cancel");
      expect(screen.getByText(b.statusTrialOver)).toBeVisible();
      expect(screen.getByText(b.trialOverText)).toBeVisible();
      expect(screen.getByText(b.notConfigured)).toBeVisible();
      expect(screen.getByText(b.checkoutCancel)).toBeVisible();
      expect(
        screen.getByRole("button", { name: b.subscribe + ", " + b.planSolo }),
      ).toBeDisabled();
    });

    it("keeps subscription management for an active plan", async () => {
      account(false, "ACTIVE");
      await showBilling(lang);
      expect(screen.getByText(b.activeText)).toBeVisible();
      expect(screen.getByText(b.periodEnd)).toBeVisible();
      expect(screen.getByRole("button", { name: b.manage })).toBeEnabled();
      expect(
        screen.getByRole("button", { name: b.upgrade + ", " + b.planClinic }),
      ).toBeEnabled();
    });

    it.each([
      ["TRIALING", 5, false, null],
      ["TRIALING", -5, false, "subscriptionTrialOver"],
      ["PAST_DUE", 5, false, "subscriptionPastDue"],
      ["CANCELED", 5, false, "subscriptionCanceled"],
      ["ACTIVE", 5, true, "subscriptionRequired"],
      ["ACTIVE", 5, false, null],
    ] as const)(
      "keeps the alert for %s (%i days, payment required: %s)",
      async (status, days, paymentRequired, key) => {
        account(false, status, days);
        show(
          lang,
          <>
            <SubscriptionAlert session={me} paymentRequired={paymentRequired} />
            <RoiBanner clinicId={1} epoch={1} version={0} />
            <TrialProbe />
          </>,
        );
        expect(isAdminAccount(me)).toBe(false);
        expect(
          screen.getByTestId("trial-probe"),
        ).toHaveTextContent(days > 0 ? "5" : "0");
        const alert = screen.getAllByRole("alert")[0];
        if (key) {
          expect(within(alert).getByText(t.dashboard[key])).toBeVisible();
          expect(
            within(alert).getByRole("link", {
              name: t.dashboard.subscriptionLink,
            }),
          ).toHaveAttribute("href", "/dashboard/billing");
        } else {
          expect(alert).toBeEmptyDOMElement();
        }
        await waitFor(() =>
          expect(screen.getByText(b.activeWaitlist).parentElement).toHaveTextContent("4"),
        );
        expect(document.body.textContent).not.toMatch(
          /essai gratuit restant|days of free trial remaining/i,
        );
      },
    );

    it.each([
      [409, "CONFLICT"],
      [400, "ADMIN_ACCOUNT"],
    ] as const)("keeps the generic error for %i %s", async (status, code) => {
      checkoutAnswer = { status, body: { code, message: e.conflict } };
      await showBilling(lang);
      fireEvent.click(
        screen.getByRole("button", { name: b.subscribe + ", " + b.planSolo }),
      );
      expect(await screen.findByText(b.errorGeneric)).toBeVisible();
      expect(screen.queryByText(e.conflict)).toBeNull();
    });
  });
});

function TrialProbe() {
  const days = useVisibleTrialDaysLeft(me.trialEndsAt, me);
  return <output data-testid="trial-probe">{days === null ? "none" : String(days)}</output>;
}

describe.each([
  ["GET /api/auth/me", () => getMe(), () => me],
  ["GET /api/clinics/{id}/billing", () => getBilling(1), () => billing],
] as const)("%s validation", (_name, read, fixture) => {
  it.each([true, false])("accepts adminAccount %s", async (value) => {
    account(value);
    await expect(read()).resolves.toMatchObject({ adminAccount: value });
  });

  it.each([
    ["true", "true"],
    ["false", "false"],
    ["", ""],
    [0, 0],
    [1, 1],
    ["yes", "yes"],
    ["object", {}],
    ["array", []],
  ] as const)("rejects non-boolean adminAccount %s", async (_label, value) => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => json({ ...fixture(), adminAccount: value })),
    );
    await expect(read()).rejects.toMatchObject({
      name: "ApiError",
      message: "Invalid adminAccount in API response",
    });
  });

  it("normalizes a missing adminAccount to false", async () => {
    const body: Record<string, unknown> = { ...fixture() };
    delete body.adminAccount;
    vi.stubGlobal("fetch", vi.fn(async () => json(body)));
    await expect(read()).resolves.toMatchObject({ adminAccount: false });
  });

  it("normalizes a null adminAccount to false", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => json({ ...fixture(), adminAccount: null })),
    );
    await expect(read()).resolves.toMatchObject({ adminAccount: false });
  });
});

describe.each(["fr", "en"] as const)("older backend (%s)", (lang) => {
  const t = dictionaries[lang];
  const b = t.billing;

  it.each(["missing", "null"] as const)(
    "shows the normal dashboard alerts when /me has adminAccount %s",
    async (legacy) => {
      legacyMe = legacy;
      account(false, "TRIALING", -5);
      visit("/dashboard");
      await signIn();
      show(lang, <Dashboard />);
      expect(
        await screen.findByText(t.dashboard.subscriptionTrialOver),
      ).toBeVisible();
      expect(
        screen.getByRole("link", { name: t.dashboard.subscriptionLink }),
      ).toHaveAttribute("href", "/dashboard/billing");
      expect(
        (await screen.findAllByText("Clinique Fictive")).length,
      ).toBeGreaterThan(0);
    },
  );

  it.each(["missing", "null"] as const)(
    "shows the normal billing page and plans when billing has adminAccount %s",
    async (legacy) => {
      legacyBilling = legacy;
      account(false, "TRIALING", 5);
      await showBilling(lang);
      const status = screen.getByRole("region", { name: b.statusTitle });
      expect(within(status).getByText(expected[lang].days)).toBeVisible();
      expect(screen.getByRole("heading", { name: b.plansTitle })).toBeVisible();
      expect(screen.queryByText(expected[lang].title)).toBeNull();
      const solo = screen.getByRole("button", {
        name: b.subscribe + ", " + b.planSolo,
      });
      expect(solo).toBeEnabled();
      expect(
        screen.getByRole("button", { name: b.subscribe + ", " + b.planClinic }),
      ).toBeEnabled();
      fireEvent.click(solo);
      await waitFor(() => expect(checkoutCalls).toEqual([{ plan: "SOLO" }]));
    },
  );
});
