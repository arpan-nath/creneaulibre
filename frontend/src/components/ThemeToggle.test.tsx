import { act, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, expect, it, vi } from "vitest";
import { setTheme, THEME_SCRIPT } from "@/lib/theme";
import { useSession } from "@/lib/session";
import { renderInLanguage } from "@/test/renderInLanguage";
import { ThemeToggle } from "./ThemeToggle";

vi.mock("@/lib/session", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/session")>()),
  useSession: vi.fn(() => ({ status: "anonymous" })),
}));

const root = document.documentElement;
const KEY = "creneaulibre.theme";

afterEach(() => {
  act(() => setTheme("system"));
  vi.mocked(useSession).mockClear();
});

it("follows the device until a theme is picked, and remembers it", async () => {
  renderInLanguage("fr", <ThemeToggle />);
  const button = (name: string) => screen.getByRole("button", { name });
  expect(button("Auto")).toHaveAttribute("aria-pressed", "true");
  expect(root).not.toHaveAttribute("data-theme");

  await userEvent.click(button("Sombre"));
  expect(button("Sombre")).toHaveAttribute("aria-pressed", "true");
  expect(button("Auto")).toHaveAttribute("aria-pressed", "false");
  expect(root).toHaveAttribute("data-theme", "dark");
  expect(localStorage.getItem(KEY)).toBe("dark");

  await userEvent.click(button("Auto"));
  expect(root).not.toHaveAttribute("data-theme");
  expect(localStorage.getItem(KEY)).toBeNull();
});

it.each([
  ["dark", "dark"],
  ["light", "light"],
  ["purple", null],
  [null, null],
])("applies the stored theme before the first paint (%s)", (stored, expected) => {
  if (stored) localStorage.setItem(KEY, stored);
  new Function(THEME_SCRIPT)();
  expect(root.getAttribute("data-theme")).toBe(expected);
});
