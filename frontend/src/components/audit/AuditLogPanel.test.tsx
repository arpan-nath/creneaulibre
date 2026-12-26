import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, expect, it, vi } from "vitest";
import { LanguageProvider } from "@/i18n/LanguageProvider";
import { ApiError, getAuditLogs } from "@/lib/api";
import { expireSession, refreshSession } from "@/lib/session";
import type { AuditLogItem, AuditLogPageResponse, UserRole } from "@/types/api";
import { AuditLogPanel } from "./AuditLogPanel";

vi.mock("@/lib/api", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/api")>()),
  getAuditLogs: vi.fn(),
}));
vi.mock("@/lib/session", () => ({
  expireSession: vi.fn(),
  refreshSession: vi.fn(async () => {}),
}));

const getLogs = vi.mocked(getAuditLogs);
const RESTRICTED = "Accès réservé au propriétaire";

const PRICE_CHANGE: AuditLogItem = {
  id: 2,
  action: "SERVICE_PRICE_CHANGED",
  entityType: "SERVICE",
  entityId: 7,
  actorUserId: 1,
  actorEmail: "owner@example.com",
  actorRole: "OWNER",
  metadata: {
    serviceName: "Massage 60 min",
    oldPriceCents: 8500,
    newPriceCents: 9500,
  },
  createdAt: "2026-12-26T15:00:00Z",
};
const SYSTEM_EVENT: AuditLogItem = {
  id: 1,
  action: "CLINIC_RENAMED",
  entityType: "CLINIC",
  entityId: null,
  actorUserId: null,
  actorEmail: null,
  actorRole: null,
  metadata: null,
  createdAt: "2026-12-25T15:00:00Z",
};

function pageOf(
  items: AuditLogItem[],
  totalElements = items.length,
): AuditLogPageResponse {
  const totalPages = Math.ceil(totalElements / 25);
  return { items, page: 0, size: 25, totalElements, totalPages };
}

function renderPanel(role: UserRole = "OWNER") {
  render(
    <LanguageProvider>
      <AuditLogPanel role={role} epoch={3} />
    </LanguageProvider>,
  );
}

/** Filters of the last request. */
const lastParams = () => getLogs.mock.lastCall?.[0];

beforeEach(() => {
  vi.clearAllMocks();
  getLogs.mockReset().mockResolvedValue(pageOf([PRICE_CHANGE, SYSTEM_EVENT]));
});

it("does not read the log for the staff", () => {
  renderPanel("STAFF");
  expect(screen.getByRole("heading", { name: RESTRICTED })).toBeVisible();
  expect(
    screen.getByRole("link", { name: "Retour au tableau de bord" }),
  ).toHaveAttribute("href", "/dashboard");
  expect(getLogs).not.toHaveBeenCalled();
});

it("lists the events for the owner", async () => {
  renderPanel();
  const [, priceRow, systemRow] = await screen.findAllByRole("row");
  const price = within(priceRow);
  expect(price.getByText("Prix modifié")).toBeVisible();
  expect(price.getByText("owner@example.com")).toBeVisible();
  expect(price.getByText("Propriétaire")).toBeVisible();
  expect(price.getByText("Service #7")).toBeVisible();
  expect(
    price.getByText("Massage 60 min : 85,00 $ → 95,00 $"),
  ).toBeVisible();

  const system = within(systemRow);
  expect(system.getByText("Système")).toBeVisible();
  expect(system.getByText("CLINIC_RENAMED")).toBeVisible();
  expect(system.getByText("—")).toBeVisible();
  expect(lastParams()).toEqual({ page: 0, size: 25 });
});

it("shows the restricted access on a 403, and stays signed in", async () => {
  getLogs.mockRejectedValue(new ApiError(403, "FORBIDDEN", "Forbidden"));
  renderPanel();
  expect(await screen.findByRole("heading", { name: RESTRICTED })).toBeVisible();
  expect(refreshSession).toHaveBeenCalled();
  expect(expireSession).not.toHaveBeenCalled();
});

it("ends the session on a 401", async () => {
  getLogs.mockRejectedValue(new ApiError(401, "UNAUTHORIZED", "Unauthorized"));
  renderPanel();
  await waitFor(() => expect(expireSession).toHaveBeenCalledWith(3));
});

it("retries after a failure", async () => {
  getLogs.mockRejectedValueOnce(new ApiError(500, null, "Oops"));
  renderPanel();
  await userEvent.click(await screen.findByRole("button", { name: "Réessayer" }));
  expect(await screen.findByText("Prix modifié", { selector: "td *" })).toBeVisible();
  expect(getLogs).toHaveBeenCalledTimes(2);
});

it("goes back to the first page when a filter changes, then resets", async () => {
  getLogs.mockResolvedValue(pageOf([PRICE_CHANGE], 30));
  renderPanel();
  expect(await screen.findByText("30 événements · Page 1 / 2")).toBeVisible();
  expect(screen.getByRole("button", { name: "Précédent" })).toBeDisabled();

  await userEvent.click(screen.getByRole("button", { name: "Suivant" }));
  expect(await screen.findByText("30 événements · Page 2 / 2")).toBeVisible();
  expect(lastParams()).toMatchObject({ page: 1 });
  await waitFor(() =>
    expect(screen.getByRole("button", { name: "Précédent" })).toBeEnabled(),
  );
  expect(screen.getByRole("button", { name: "Suivant" })).toBeDisabled();

  await userEvent.selectOptions(screen.getByLabelText("Action"), "SLOT_CREATED");
  expect(lastParams()).toMatchObject({ page: 0, action: "SLOT_CREATED" });

  await userEvent.click(
    screen.getByRole("button", { name: "Réinitialiser les filtres" }),
  );
  await waitFor(() => expect(lastParams()).toEqual({ page: 0, size: 25 }));
  expect(
    screen.queryByRole("button", { name: "Réinitialiser les filtres" }),
  ).toBeNull();
});

it("tells an empty log from filters without a match", async () => {
  getLogs.mockResolvedValue(pageOf([]));
  renderPanel();
  expect(await screen.findByText(/^Aucun événement pour l'instant/)).toBeVisible();
  await userEvent.selectOptions(screen.getByLabelText("Type d'élément"), "SLOT");
  expect(
    await screen.findByText("Aucun événement ne correspond à ces filtres."),
  ).toBeVisible();
});

it("does not send a range that ends before it starts", async () => {
  renderPanel();
  await screen.findAllByRole("row");
  fireEvent.change(screen.getByLabelText("Du"), {
    target: { value: "2026-12-26" },
  });
  expect(lastParams()).toMatchObject({ from: "2026-12-26T05:00:00.000Z" });
  const calls = getLogs.mock.calls.length;
  fireEvent.change(screen.getByLabelText("Au"), {
    target: { value: "2026-12-25" },
  });
  expect(screen.getByLabelText("Au")).toBeInvalid();
  expect(getLogs).toHaveBeenCalledTimes(calls);
});

it("aborts a request replaced by a newer one", async () => {
  getLogs.mockReturnValueOnce(new Promise(() => {}));
  renderPanel();
  const signal = getLogs.mock.calls[0][1];
  await userEvent.selectOptions(screen.getByLabelText("Action"), "SLOT_CREATED");
  expect(signal?.aborted).toBe(true);
  expect(await screen.findAllByRole("row")).toHaveLength(3);
});
