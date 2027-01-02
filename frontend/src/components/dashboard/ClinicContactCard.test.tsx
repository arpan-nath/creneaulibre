import { fireEvent, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, expect, it, vi } from "vitest";
import type { Lang } from "@/i18n/dictionaries";
import { ApiError, updateClinicContact } from "@/lib/api";
import { updateSessionContact, type Session } from "@/lib/session";
import { renderInLanguage } from "@/test/renderInLanguage";
import { ServicesPanel } from "./ServicesPanel";
import { toMessageKey } from "./shared";

vi.mock("next/navigation", () => import("@/test/navigation"));
vi.mock("next/link", () => import("@/test/navigation"));
vi.mock("@/lib/api", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/api")>()),
  getMe: vi.fn(() => new Promise(() => {})),
  updateClinicContact: vi.fn(),
}));
vi.mock("@/lib/session", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/session")>()),
  updateSessionContact: vi.fn(),
}));

const onError = vi.fn(toMessageKey);

function renderCard(contact: Partial<Session>, lang: Lang = "fr") {
  const session: Session = {
    clinicId: 1,
    clinicSlug: "clinique-test",
    clinicName: "Clinique Test",
    email: "test@example.com",
    role: "OWNER",
    subscriptionPlan: "SOLO",
    subscriptionStatus: "ACTIVE",
    trialEndsAt: null,
    adminAccount: false,
    address: "12, rue Masson",
    phone: null,
    ...contact,
  };
  renderInLanguage(
    lang,
    <ServicesPanel
      session={session}
      services={[]}
      onError={onError}
      onSaved={() => {}}
    />,
  );
}

const address = () => screen.getByLabelText<HTMLInputElement>(/^Adresse/);
const phone = () =>
  screen.getByLabelText<HTMLInputElement>(/^Téléphone de l'établissement/);
const save = () =>
  userEvent.click(screen.getByRole("button", { name: "Enregistrer" }));

beforeEach(() => vi.clearAllMocks());

it("lets the owner save, and updates the session", async () => {
  const saved = { clinicId: 1, address: null, phone: "514-555-0123" };
  vi.mocked(updateClinicContact).mockResolvedValue(saved);
  renderCard({});
  expect(address()).toHaveValue("12, rue Masson");
  expect(address()).toHaveAttribute("maxlength", "255");
  expect(phone()).toHaveAttribute("maxlength", "40");

  await userEvent.clear(address());
  await userEvent.type(address(), "   ");
  await userEvent.type(phone(), " 514-555-0123 ");
  await save();
  expect(updateClinicContact).toHaveBeenCalledWith(1, {
    address: null,
    phone: "514-555-0123",
  });
  expect(updateSessionContact).toHaveBeenCalledWith(saved);
  expect(
    screen.getByText("Les coordonnées sont enregistrées."),
  ).toBeVisible();
});

it.each([
  ["the phone", phone, "514", { phone: "514" }],
  ["the address", address, "1, rue Roy", { address: "1, rue Roy" }],
  ["a cleared address", address, "", { address: null }],
])("only sends %s when it alone changed", async (_, input, value, body) => {
  vi.mocked(updateClinicContact).mockResolvedValue({
    clinicId: 1,
    address: null,
    phone: null,
  });
  renderCard({});
  fireEvent.change(input(), { target: { value } });
  await save();
  // Strict: an undefined field would not count as absent.
  expect(vi.mocked(updateClinicContact).mock.calls[0][1]).toStrictEqual(body);
});

it("does not call the API when nothing changed", async () => {
  renderCard({});
  fireEvent.change(address(), { target: { value: " 12, rue Masson  " } });
  fireEvent.change(phone(), { target: { value: "  " } });
  await save();
  expect(updateClinicContact).not.toHaveBeenCalled();
  expect(updateSessionContact).not.toHaveBeenCalled();
  expect(screen.getByText("Les coordonnées sont enregistrées.")).toBeVisible();
  // The drafts are gone.
  expect(address()).toHaveValue("12, rue Masson");
  expect(phone()).toHaveValue("");
});

it("refuses control characters before sending", async () => {
  renderCard({});
  fireEvent.change(address(), { target: { value: "12\true Masson" } });
  await save();
  expect(updateClinicContact).not.toHaveBeenCalled();
  expect(address()).toBeInvalid();
  expect(address()).toHaveFocus();
});

it.each([
  [400, "VALIDATION_ERROR", /informations ont été refusées/],
  [401, "UNAUTHORIZED", /session a expiré/],
  [403, "FORBIDDEN", /Seul le propriétaire/],
  [0, null, /confirmer l'enregistrement/],
])("explains a failure and keeps the input (%i)", async (status, code, text) => {
  vi.mocked(updateClinicContact).mockRejectedValue(
    new ApiError(status, code, "Failed"),
  );
  renderCard({});
  await userEvent.type(phone(), "514");
  await save();
  await waitFor(() => expect(screen.getByText(text)).toBeVisible());
  expect(onError).toHaveBeenCalledTimes(1);
  expect(phone()).toHaveValue("514");
  expect(updateSessionContact).not.toHaveBeenCalled();
});

it.each([
  ["fr", "Coordonnées de l'établissement", "Non renseigné", "Enregistrer"],
  ["en", "Business contact details", "Not set", "Save"],
] as const)("is read-only for the staff (%s)", (lang, title, none, button) => {
  renderCard({ role: "STAFF" }, lang);
  const card = screen.getByRole("region", { name: title });
  expect(card).toHaveTextContent("12, rue Masson");
  expect(card).toHaveTextContent(none);
  expect(card.querySelector("input, textarea, button")).toBeNull();
  expect(screen.queryByRole("button", { name: button })).toBeNull();
});
