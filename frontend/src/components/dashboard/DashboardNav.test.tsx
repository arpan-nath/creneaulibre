import { render, screen } from "@testing-library/react";
import { expect, it } from "vitest";
import { LanguageProvider } from "@/i18n/LanguageProvider";
import type { UserRole } from "@/types/api";
import { DashboardNav } from "./DashboardNav";

function renderNav(role: UserRole) {
  render(
    <LanguageProvider>
      <DashboardNav role={role} />
    </LanguageProvider>,
  );
}

it("links to the audit log for the owner", () => {
  renderNav("OWNER");
  expect(screen.getAllByRole("link")).toHaveLength(5);
  expect(screen.getByRole("link", { name: "Journal d'audit" })).toHaveAttribute(
    "href",
    "/dashboard/audit",
  );
});

it("hides the audit log from the staff", () => {
  renderNav("STAFF");
  expect(screen.getAllByRole("link")).toHaveLength(4);
  expect(screen.queryByRole("link", { name: "Journal d'audit" })).toBeNull();
});
