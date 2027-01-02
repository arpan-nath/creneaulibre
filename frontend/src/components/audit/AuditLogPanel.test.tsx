import {
  act,
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, expect, it, vi } from "vitest";
import { LanguageProvider } from "@/i18n/LanguageProvider";
import { ApiError, getAuditLogs } from "@/lib/api";
import { AUDIT_ACTIONS } from "@/lib/audit";
import { renderInLanguage } from "@/test/renderInLanguage";
import { expireSession, refreshSession } from "@/lib/session";
import type { AuditLogItem, AuditLogPageResponse, UserRole } from "@/types/api";
import { AuditLogPanel } from "./AuditLogPanel";

vi.mock("@/lib/api", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/api")>()),
  getAuditLogs: vi.fn(),
}));
vi.mock("next/navigation", () => import("@/test/navigation"));
vi.mock("next/link", () => import("@/test/navigation"));
vi.mock("@/lib/session", () => ({
  useSession: () => ({ status: "anonymous" }),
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
  page = 0,
): AuditLogPageResponse {
  const totalPages = Math.ceil(totalElements / 25);
  return { items, page, size: 25, totalElements, totalPages };
}

function renderPanel(role: UserRole = "OWNER") {
  render(
    <LanguageProvider>
      <AuditLogPanel role={role} epoch={3} />
    </LanguageProvider>,
  );
}

const FAILURE = new ApiError(500, null, "Oops");
const LOAD_FAILED = /^Impossible de charger le journal d'audit/;

const button = (name: string) => screen.getByRole("button", { name });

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
  getLogs.mockImplementation(async (params) =>
    pageOf([PRICE_CHANGE], 30, params?.page),
  );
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

it("only offers the actions of the backend, but translates the others", async () => {
  const actions = ["SLOT_UPDATED", "SLOT_DELETED", "SERVICE_DELETED"];
  getLogs.mockResolvedValue(
    pageOf(actions.map((action, id) => ({ ...SYSTEM_EVENT, id, action }))),
  );
  renderPanel();
  for (const label of ["Créneau modifié", "Créneau supprimé", "Service supprimé"]) {
    expect(await screen.findByText(label, { selector: "td *" })).toBeVisible();
  }
  const options = within(screen.getByLabelText("Action"))
    .getAllByRole<HTMLOptionElement>("option")
    .map((option) => option.value);
  expect(options).toEqual(["", ...AUDIT_ACTIONS]);
  for (const action of actions) expect(options).not.toContain(action);
});

it("stays on the displayed page until the next one is loaded", async () => {
  let resolve: (data: AuditLogPageResponse) => void = () => {};
  getLogs
    .mockResolvedValueOnce(pageOf([PRICE_CHANGE], 60))
    .mockReturnValueOnce(new Promise((done) => (resolve = done)));
  renderPanel();
  await screen.findByText("60 événements · Page 1 / 3");
  await userEvent.click(button("Suivant"));
  expect(lastParams()).toMatchObject({ page: 1 });
  expect(screen.getByText("60 événements · Page 1 / 3")).toBeVisible();
  expect(button("Précédent")).toBeDisabled();
  expect(button("Suivant")).toBeDisabled();

  await act(async () => resolve(pageOf([SYSTEM_EVENT], 60, 1)));
  expect(screen.getByText("60 événements · Page 2 / 3")).toBeVisible();
  expect(screen.getByText("CLINIC_RENAMED")).toBeVisible();
  expect(button("Précédent")).toBeEnabled();
  expect(button("Suivant")).toBeEnabled();
});

it("keeps the events when a refresh fails, then retries", async () => {
  renderPanel();
  await screen.findAllByRole("row");
  getLogs.mockRejectedValueOnce(FAILURE);
  await userEvent.click(button("Actualiser"));

  const alert = await screen.findByText(LOAD_FAILED);
  expect(screen.getByRole("alert")).toContainElement(alert);
  const table = screen.getByRole("table");
  expect(within(table).getAllByRole("row")).toHaveLength(3);
  expect(screen.getByText("2 événements · Page 1 / 1")).toBeVisible();
  for (const element of [alert, button("Réessayer")]) {
    expect(element.compareDocumentPosition(table)).toBe(
      Node.DOCUMENT_POSITION_FOLLOWING,
    );
  }

  getLogs.mockResolvedValueOnce(pageOf([SYSTEM_EVENT]));
  await userEvent.click(button("Réessayer"));
  expect(await screen.findByText("1 événement · Page 1 / 1")).toBeVisible();
  expect(screen.queryByRole("alert")).toBeNull();
  expect(screen.queryByRole("button", { name: "Réessayer" })).toBeNull();
});

it.each(["Réessayer", "Suivant"])(
  "keeps the page when the next one fails, then reads it with %s",
  async (name) => {
    getLogs.mockImplementation(async (params) =>
      pageOf([PRICE_CHANGE], 30, params?.page),
    );
    renderPanel();
    await screen.findByText("30 événements · Page 1 / 2");
    getLogs.mockRejectedValueOnce(FAILURE);
    await userEvent.click(button("Suivant"));
    expect(await screen.findByText(LOAD_FAILED)).toBeVisible();
    expect(screen.getAllByRole("row")).toHaveLength(2);
    expect(screen.getByText("30 événements · Page 1 / 2")).toBeVisible();
    expect(button("Précédent")).toBeDisabled();

    await userEvent.click(button(name));
    expect(await screen.findByText("30 événements · Page 2 / 2")).toBeVisible();
    expect(lastParams()).toMatchObject({ page: 1 });
    expect(getLogs).toHaveBeenCalledTimes(3);
    expect(screen.queryByRole("alert")).toBeNull();
  },
);

it("shows no events when the first read fails", async () => {
  getLogs.mockRejectedValue(FAILURE);
  renderPanel();
  expect(await screen.findByText(LOAD_FAILED)).toBeVisible();
  expect(button("Réessayer")).toBeVisible();
  expect(screen.queryByRole("table")).toBeNull();
  expect(screen.queryByRole("button", { name: "Actualiser" })).toBeNull();
});

it("does not show the events of other filters after a failure", async () => {
  renderPanel();
  await screen.findAllByRole("row");
  getLogs.mockRejectedValueOnce(FAILURE);
  await userEvent.selectOptions(screen.getByLabelText("Action"), "SLOT_CREATED");
  expect(await screen.findByText(LOAD_FAILED)).toBeVisible();
  expect(screen.queryByRole("table")).toBeNull();
});

it("restricts the access when a refresh gets a 403", async () => {
  renderPanel();
  await screen.findAllByRole("row");
  getLogs.mockRejectedValueOnce(new ApiError(403, "FORBIDDEN", "Forbidden"));
  await userEvent.click(button("Actualiser"));
  expect(await screen.findByRole("heading", { name: RESTRICTED })).toBeVisible();
  expect(screen.queryByRole("table")).toBeNull();
});

it("ends the session when a refresh gets a 401", async () => {
  renderPanel();
  await screen.findAllByRole("row");
  getLogs.mockRejectedValueOnce(new ApiError(401, "UNAUTHORIZED", "Unauthorized"));
  await userEvent.click(button("Actualiser"));
  await waitFor(() => expect(expireSession).toHaveBeenCalledWith(3));
});

it.each([
  ["fr", "Coordonnées de l'établissement modifiées", "Établissement", "Type d'élément"],
  ["en", "Business contact details updated", "Business", "Item type"],
] as const)("shows and filters the contact updates (%s)", async (lang, action, entity, type) => {
  getLogs.mockResolvedValue(
    pageOf([
      {
        ...PRICE_CHANGE,
        action: "CLINIC_CONTACT_UPDATED",
        entityType: "CLINIC",
        entityId: 1,
        metadata: { addressSet: true, phoneSet: false, fieldsChanged: ["phone"] },
      },
    ]),
  );
  renderInLanguage(lang, <AuditLogPanel role="OWNER" epoch={3} />);
  const table = within(await screen.findByRole("table"));
  expect(table.getByText(action)).toBeVisible();
  expect(table.getByText(`${entity} #1`)).toBeVisible();
  await userEvent.selectOptions(screen.getByLabelText("Action"), action);
  await userEvent.selectOptions(screen.getByLabelText(type), entity);
  expect(lastParams()).toMatchObject({
    action: "CLINIC_CONTACT_UPDATED",
    entityType: "CLINIC",
  });
});

it.each([
  [
    "fr",
    [
      ["Désinscription des SMS (STOP)", "Patient (STOP)", "Réponse par SMS · Canal : SMS"],
      ["Désinscription des SMS annulée (START)", "Patient (START)", "Réponse par SMS · Canal : SMS"],
      ["SMS bloqués par l'opérateur (21610)", "Opérateur (21610)", "Envoi refusé par Twilio (erreur 21610) · Canal : SMS"],
      ["Désinscription des courriels", "Patient (lien de désinscription)", "Lien de désinscription · Canal : Courriel"],
    ],
  ],
  [
    "en",
    [
      ["Unsubscribed from SMS (STOP)", "Patient (STOP)", "Text message reply · Channel: SMS"],
      ["SMS opt-out cancelled (START)", "Patient (START)", "Text message reply · Channel: SMS"],
      ["SMS blocked by the carrier (21610)", "Carrier (21610)", "Message refused by Twilio (error 21610) · Channel: SMS"],
      ["Unsubscribed from emails", "Patient (unsubscribe link)", "Unsubscribe link · Channel: Email"],
    ],
  ],
] as const)("shows and filters the choices of the patients (%s)", async (lang, expected) => {
  const choices = [
    ["WAITLIST_SMS_OPTED_OUT", "TWILIO_WEBHOOK", "SMS"],
    ["WAITLIST_SMS_OPTED_IN", "TWILIO_WEBHOOK", "SMS"],
    ["WAITLIST_SMS_CARRIER_OPT_OUT_21610", "TWILIO_21610", "SMS"],
    ["WAITLIST_EMAIL_UNSUBSCRIBED", "PUBLIC_UNSUBSCRIBE", "EMAIL"],
  ] as const;
  getLogs.mockResolvedValue(
    pageOf(
      choices.map(([action, source, channel], id) => ({
        ...SYSTEM_EVENT,
        id,
        action,
        entityType: "WAITLIST_ENTRY",
        entityId: 7,
        metadata: { source, channel },
      })),
    ),
  );
  renderInLanguage(lang, <AuditLogPanel role="OWNER" epoch={3} />);
  const [, ...rows] = await screen.findAllByRole("row");
  expect(rows).toHaveLength(choices.length);
  for (const [index, texts] of expected.entries()) {
    const row = within(rows[index]);
    for (const text of texts) expect(row.getByText(text)).toBeVisible();
  }
  for (const [index, [action]] of choices.entries()) {
    await userEvent.selectOptions(
      screen.getByLabelText("Action"),
      expected[index][0],
    );
    expect(lastParams()).toMatchObject({ page: 0, action });
  }
});
