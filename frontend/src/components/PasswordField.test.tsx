import { screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { expect, it, vi } from "vitest";
import { useSession } from "@/lib/session";
import { renderInLanguage } from "@/test/renderInLanguage";
import { AuthForm } from "./AuthForm";
import { PasswordField } from "./fields";

vi.mock("next/navigation", () => import("@/test/navigation"));
vi.mock("next/link", () => import("@/test/navigation"));
vi.mock("@/lib/session", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/session")>()),
  useSession: vi.fn(() => ({ status: "anonymous" })),
}));

it("shows and hides the password without losing it", async () => {
  renderInLanguage("fr", <AuthForm />);
  const input = screen.getByLabelText("Mot de passe");
  expect(input).toHaveAttribute("type", "password");
  await userEvent.type(input, "secret123");

  await userEvent.click(
    screen.getByRole("button", { name: "Afficher, Mot de passe" }),
  );
  expect(input).toHaveAttribute("type", "text");
  expect(input).toHaveValue("secret123");

  await userEvent.click(
    screen.getByRole("button", { name: "Masquer, Mot de passe" }),
  );
  expect(input).toHaveAttribute("type", "password");
  expect(useSession).toHaveBeenCalled();
});

it("is masked again while it is sent", async () => {
  const props = { id: "p", name: "p", label: "Password", onChange() {} };
  renderInLanguage(
    "en",
    <>
      <PasswordField {...props} value="x" />
      <PasswordField {...props} id="q" label="Sent" value="x" readOnly />
    </>,
  );
  await userEvent.click(screen.getByRole("button", { name: "Show, Sent" }));
  expect(screen.getByLabelText("Sent")).toHaveAttribute("type", "password");
});
