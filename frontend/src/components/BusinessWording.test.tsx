import { Footer } from "./Footer";
import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import LoginPage from "@/app/(site)/login/page";
import { dictionaries, type Lang } from "@/i18n/dictionaries";
import { ApiError, getMe, registerClinic } from "@/lib/api";
import { refreshSession } from "@/lib/session";
import { visit } from "@/test/navigation";
import { renderInLanguage } from "@/test/renderInLanguage";

vi.mock("next/navigation", () => import("@/test/navigation"));
vi.mock("next/link", () => import("@/test/navigation"));
vi.mock("@/lib/api", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/api")>()),
  getMe: vi.fn(),
  registerClinic: vi.fn(),
}));

beforeEach(async () => {
  vi.clearAllMocks();
  vi.mocked(getMe).mockRejectedValue(new ApiError(401, null, "Oops"));
  await refreshSession();
  window.history.replaceState(null, "", "/login?mode=register");
  visit("/login?mode=register");
});

afterEach(() => {
  window.history.replaceState(null, "", "/");
  visit("/");
});

type ErrorCase = {
  code: "CLINIC_SLUG_EXISTS" | null;
  message: string;
};

const cases: {
  lang: Lang;
  label: string;
  email: string;
  password: string;
  submit: string;
  errors: ErrorCase[];
}[] = [
  {
    lang: "fr",
    label: "Nom de votre établissement",
    email: "Courriel",
    password: "Mot de passe",
    submit: "Créer le compte",
    errors: [
      {
        code: "CLINIC_SLUG_EXISTS",
        message:
          "Un établissement est déjà inscrit sous ce nom. Choisissez un autre nom, par exemple en ajoutant votre quartier ou votre ville.",
      },
      {
        code: null,
        message:
          "Ces informations sont déjà utilisées par un autre compte. Modifiez le nom de votre établissement ou le courriel, ou connectez-vous.",
      },
    ],
  },
  {
    lang: "en",
    label: "Your business name",
    email: "Email",
    password: "Password",
    submit: "Create account",
    errors: [
      {
        code: "CLINIC_SLUG_EXISTS",
        message:
          "A business is already registered under this name. Choose another name, for example by adding your neighbourhood or city.",
      },
      {
        code: null,
        message:
          "This information is already used by another account. Change your business name or the email, or sign in.",
      },
    ],
  },
];

describe.each(cases)("sign-up business wording ($lang)", (c) => {
  it("renders the business name label", async () => {
    renderInLanguage(c.lang, <LoginPage />);
    const field = await screen.findByLabelText(c.label, { exact: true });
    expect(field).toBeVisible();
    expect((field as HTMLInputElement).labels?.[0].textContent).toBe(c.label);
  });

  it.each(c.errors)(
    "renders the existing-account error ($code)",
    async ({ code, message }) => {
      vi.mocked(registerClinic).mockRejectedValue(
        new ApiError(409, code, "Conflict"),
      );
      renderInLanguage(c.lang, <LoginPage />);
      const name = dictionaries[c.lang].auth;
      await userEvent.type(
        await screen.findByLabelText(name.clinicName),
        "Salon fictif",
      );
      await userEvent.type(screen.getByLabelText(c.email), "test@example.com");
      await userEvent.type(screen.getByLabelText(c.password), "motdepasse123");
      await userEvent.click(screen.getByRole("button", { name: c.submit }));
      await waitFor(() =>
        expect(
          within(screen.getByRole("tabpanel")).getByRole("alert").textContent,
        ).toBe(message),
      );
      expect(registerClinic).toHaveBeenCalledTimes(1);
    },
  );
});

it.each([
  {
    lang: "fr" as const,
    plan: "Clinique",
    tagline:
      "Gestion de liste d'attente et alertes de créneaux annulés pour cliniques et salons.",
    plans: "Pour les cliniques et les salons avec une équipe.",
    demo: "Clinique fictive déjà remplie. Aucune inscription requise.",
  },
  {
    lang: "en" as const,
    plan: "Clinic",
    tagline:
      "Waitlist management and cancelled-slot alerts for clinics and salons.",
    plans: "For clinics and salons with a team.",
    demo: "A fictional clinic, already filled in. No sign-up required.",
  },
])("keeps the plan name, tagline and demo wording ($lang)", (c) => {
  renderInLanguage(c.lang, <Footer />);
  expect(screen.getByText(c.tagline, { exact: true }).textContent).toBe(
    c.tagline,
  );
  const t = dictionaries[c.lang];
  expect(t.billing.planClinic).toBe(c.plan);
  expect(t.footer.tagline).toBe(c.tagline);
  expect(t.home.planClinicFor).toBe(c.plans);
  expect(t.home.demoHint).toBe(c.demo);
});
