import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import DashboardAuditPage from "@/app/(site)/dashboard/audit/page";
import LoginPage from "@/app/(site)/login/page";
import {
  ApiError,
  getMe,
  loginClinic,
  registerClinic,
} from "@/lib/api";
import { refreshSession, signIn } from "@/lib/session";
import { currentUrl, visit } from "@/test/navigation";
import { renderInLanguage } from "@/test/renderInLanguage";
import type { AuthResponse, MeResponse } from "@/types/api";

vi.mock("next/navigation", () => import("@/test/navigation"));
vi.mock("next/link", () => import("@/test/navigation"));
vi.mock("@/lib/api", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/api")>()),
  getMe: vi.fn(),
  loginClinic: vi.fn(),
  registerClinic: vi.fn(),
}));

const ME: MeResponse = {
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

const replaceState = window.history.replaceState.bind(window.history);

/** Next follows history.replaceState: so must the router of the tests. */
function open(url: string) {
  replaceState(null, "", url);
  visit(url);
  vi.spyOn(window.history, "replaceState").mockImplementation(
    (data, unused, next) => {
      replaceState(data, unused, next);
      visit(String(next));
    },
  );
}

beforeEach(async () => {
  vi.clearAllMocks();
  vi.mocked(getMe).mockRejectedValue(new ApiError(401, null, "Oops"));
  await refreshSession();
  // The body of these responses is not used.
  for (const accept of [loginClinic, registerClinic]) {
    vi.mocked(accept).mockImplementation(async () => {
      vi.mocked(getMe).mockResolvedValue(ME);
      return {} as AuthResponse;
    });
  }
});

afterEach(() => {
  vi.restoreAllMocks();
  replaceState(null, "", "/");
});

const tab = (name: string) => screen.getByRole("tab", { name });

async function submit(name = "Se connecter") {
  await userEvent.type(screen.getByLabelText("Courriel"), "test@example.com");
  await userEvent.type(screen.getByLabelText("Mot de passe"), "motdepasse123");
  await userEvent.click(screen.getByRole("button", { name }));
}

it.each([
  ["/login", "/dashboard"],
  ["/login?next=/admin/stats", "/admin/stats"],
  ["/login?next=%2Fadmin%2Fstats", "/admin/stats"],
  ["/login?next=https://evil.example", "/dashboard"],
  ["/login?next=//evil.example", "/dashboard"],
  ["/login?next=/%5Cevil.example", "/dashboard"],
  ["/login?next=/%09/evil.example", "/dashboard"],
  ["/login?next=/login", "/dashboard"],
])("signs in from %s, then opens %s", async (url, destination) => {
  open(url);
  renderInLanguage("fr", <LoginPage />);
  await submit();
  await waitFor(() => expect(currentUrl()).toBe(destination));
  expect(loginClinic).toHaveBeenCalledTimes(1);
});

it("opens the next page at once when already signed in", async () => {
  vi.mocked(getMe).mockResolvedValue(ME);
  await signIn();
  open("/login?next=/admin/stats");
  renderInLanguage("fr", <LoginPage />);
  await waitFor(() => expect(currentUrl()).toBe("/admin/stats"));
});

it("keeps the next page when switching between the tabs", async () => {
  open("/login?next=/admin/stats");
  renderInLanguage("fr", <LoginPage />);
  await userEvent.click(tab("Inscription"));
  expect(currentUrl()).toBe("/login?mode=register&next=/admin/stats");
  expect(tab("Inscription")).toHaveAttribute("aria-selected", "true");
  await userEvent.click(tab("Connexion"));
  expect(currentUrl()).toBe("/login?next=/admin/stats");

  await userEvent.click(tab("Inscription"));
  await userEvent.type(screen.getByLabelText("Nom de votre établissement"), "Test");
  await submit("Créer le compte");
  await waitFor(() => expect(currentUrl()).toBe("/admin/stats"));
  expect(registerClinic).toHaveBeenCalledTimes(1);
});

it("drops an unsafe next page when switching between the tabs", async () => {
  open("/login?next=//evil.example");
  renderInLanguage("fr", <LoginPage />);
  await userEvent.click(tab("Inscription"));
  expect(currentUrl()).toBe("/login?mode=register");
  await userEvent.click(tab("Connexion"));
  expect(currentUrl()).toBe("/login");
});

it("still sends the other protected pages to /login alone", async () => {
  open("/dashboard/audit");
  renderInLanguage("fr", <DashboardAuditPage />);
  await waitFor(() => expect(currentUrl()).toBe("/login"));
});
