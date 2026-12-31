import { cleanup, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { useState } from "react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import type { Lang } from "@/i18n/dictionaries";
import {
  ApiError,
  attestWaitlistConsent,
  createWaitlistEntry,
} from "@/lib/api";
import type { Session } from "@/lib/session";
import { renderInLanguage } from "@/test/renderInLanguage";
import type { WaitlistEntryDto } from "@/types/api";
import { toMessageKey } from "./shared";
import { WaitlistPanel } from "./WaitlistPanel";

vi.mock("next/navigation", () => import("@/test/navigation"));
vi.mock("next/link", () => import("@/test/navigation"));
vi.mock("@/lib/api", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/api")>()),
  getMe: vi.fn(() => new Promise(() => {})),
  attestWaitlistConsent: vi.fn(),
  createWaitlistEntry: vi.fn(),
}));

const ENTRY: WaitlistEntryDto = {
  id: 7,
  clinicId: 1,
  serviceId: 1,
  patientName: "Marie Roy",
  patientEmail: "marie@example.com",
  patientPhone: "+15145550199",
  notifyChannel: "BOTH",
  status: "WAITING",
  createdAt: "2026-12-20T15:00:00Z",
  smsStatus: "OK",
  emailStatus: "OK",
};

const onRefresh = vi.fn();

function Panel({
  initial,
  role,
}: {
  initial: WaitlistEntryDto[];
  role: Session["role"];
}) {
  const [entries, setEntries] = useState(initial);
  return (
    <WaitlistPanel
      session={{
        clinicId: 1,
        clinicSlug: "clinique-test",
        clinicName: "Clinique Test",
        email: "test@example.com",
        role,
        subscriptionPlan: "SOLO",
        subscriptionStatus: "ACTIVE",
        trialEndsAt: null,
        address: null,
        phone: null,
      }}
      services={[{ id: 1, clinicId: 1, name: "Nettoyage", durationMinutes: 30 }]}
      entries={entries}
      onError={toMessageKey}
      onSaved={(saved) =>
        setEntries((current) => [
          ...current.filter(({ id }) => id !== saved.id),
          saved,
        ])
      }
      onRefresh={onRefresh}
    />
  );
}

function renderPanel(
  entries: Partial<WaitlistEntryDto>[] = [],
  lang: Lang = "fr",
  role: Session["role"] = "OWNER",
) {
  renderInLanguage(
    lang,
    <Panel
      initial={entries.map((entry) => ({ ...ENTRY, ...entry }))}
      role={role}
    />,
  );
}

const TEXTS = {
  fr: {
    sms: "Je confirme que ce patient a accepté de recevoir des messages de Clinique Test par SMS au sujet des places libérées.",
    email:
      "Je confirme que ce patient a accepté de recevoir des messages de Clinique Test par courriel au sujet des places libérées.",
    emailField: /^Courriel( \(facultatif\))?$/,
    phoneField: /^Téléphone/,
    name: "Nom du patient",
    channel: "Prévenir par",
    add: "Ajouter un patient",
    required:
      "Cochez cette case pour confirmer le consentement du patient pour ce canal.",
    refused:
      "Le consentement du patient doit être confirmé pour chaque moyen de contact saisi.",
    added: "Le patient est ajouté à la liste d'attente.",
    list: "Consentement par canal",
    ok: ["Courriel autorisé", "SMS autorisé"],
    missing: [
      "Courriel : Consentement manquant",
      "SMS : Consentement manquant",
    ],
    optedOut: ["Courriel : Désinscrit", "SMS : Désinscrit (STOP)"],
    confirm: "Confirmer le consentement",
    confirmed: "Consentement confirmé (SMS) : Marie Roy.",
    conflict: /^Ce consentement ne peut pas être confirmé/,
  },
  en: {
    sms: "I confirm that this patient agreed to receive messages from Clinique Test by text message (SMS) about freed-up slots.",
    email:
      "I confirm that this patient agreed to receive messages from Clinique Test by email about freed-up slots.",
    emailField: /^Email( \(optional\))?$/,
    phoneField: /^Phone/,
    name: "Patient name",
    channel: "Notify by",
    add: "Add a patient",
    required: "Check this box to confirm the patient's consent for this channel.",
    refused:
      "The patient's consent must be confirmed for each contact method entered.",
    added: "The patient has been added to the waitlist.",
    list: "Consent by channel",
    ok: ["Email allowed", "SMS allowed"],
    missing: ["Email: Consent missing", "SMS: Consent missing"],
    optedOut: ["Email: Unsubscribed", "SMS: Unsubscribed (STOP)"],
    confirm: "Confirm consent",
    confirmed: "Consent confirmed (SMS): Marie Roy.",
    conflict: /^This consent cannot be confirmed/,
  },
} as const;

beforeEach(() => {
  vi.clearAllMocks();
  vi.mocked(createWaitlistEntry).mockResolvedValue(ENTRY);
});

const box = (name: string) => screen.getByRole("checkbox", { name });
const queryBox = (name: string) => screen.queryByRole("checkbox", { name });

describe.each(["fr", "en"] as const)("adding a patient (%s)", (lang) => {
  const text = TEXTS[lang];
  const emailField = () =>
    screen.getByRole("textbox", { name: text.emailField });
  const phoneField = () => screen.getByLabelText(text.phoneField);
  const submit = () =>
    userEvent.click(screen.getByRole("button", { name: text.add }));

  async function fillIn() {
    await userEvent.type(screen.getByLabelText(text.name), "Marie Roy");
    await userEvent.selectOptions(screen.getByLabelText("Service"), "1");
  }

  it("asks for a consent only for the contacts entered", async () => {
    renderPanel([], lang);
    expect(screen.queryAllByRole("checkbox")).toHaveLength(0);
    await userEvent.type(phoneField(), "5");
    expect(box(text.sms)).not.toBeChecked();
    expect(queryBox(text.email)).toBeNull();
    await userEvent.type(emailField(), "m");
    expect(box(text.email)).not.toBeChecked();

    // A cleared contact takes its attestation back.
    await userEvent.click(box(text.sms));
    await userEvent.clear(phoneField());
    expect(queryBox(text.sms)).toBeNull();
    await userEvent.type(phoneField(), "5");
    expect(box(text.sms)).not.toBeChecked();
  });

  it("requires and sends the consent of each channel", async () => {
    renderPanel([], lang, "STAFF");
    await fillIn();
    await userEvent.type(emailField(), "marie@example.com");
    await userEvent.type(phoneField(), "514 555-0199");
    await submit();
    expect(screen.getAllByText(text.required)).toHaveLength(2);
    expect(box(text.email)).toHaveFocus();
    await userEvent.click(box(text.email));
    await submit();
    expect(screen.getAllByText(text.required)).toHaveLength(1);
    expect(box(text.sms)).toHaveFocus();
    expect(createWaitlistEntry).not.toHaveBeenCalled();

    await userEvent.click(box(text.sms));
    await submit();
    expect(await screen.findByText(text.added)).toBeVisible();
    expect(createWaitlistEntry).toHaveBeenCalledExactlyOnceWith(1, {
      serviceId: 1,
      patientName: "Marie Roy",
      notifyChannel: "EMAIL",
      patientEmail: "marie@example.com",
      emailConsentAttested: true,
      patientPhone: "+15145550199",
      smsConsentAttested: true,
    });

    // The next patient starts from scratch.
    await userEvent.type(emailField(), "a");
    expect(box(text.email)).not.toBeChecked();
  });

  it("sends nothing about a channel left empty", async () => {
    renderPanel([], lang);
    await fillIn();
    await userEvent.selectOptions(screen.getByLabelText(text.channel), "SMS");
    await userEvent.type(phoneField(), "514 555-0199");
    await userEvent.click(box(text.sms));
    await submit();
    expect(await screen.findByText(text.added)).toBeVisible();
    expect(vi.mocked(createWaitlistEntry).mock.calls[0][1]).toEqual({
      serviceId: 1,
      patientName: "Marie Roy",
      notifyChannel: "SMS",
      patientPhone: "+15145550199",
      smsConsentAttested: true,
    });
  });

  it("explains a consent refused by the API", async () => {
    vi.mocked(createWaitlistEntry).mockRejectedValue(
      new ApiError(400, "CONSENT_REQUIRED", "Consent required"),
    );
    renderPanel([], lang);
    await fillIn();
    await userEvent.type(emailField(), "marie@example.com");
    await userEvent.click(box(text.email));
    await submit();
    expect(await screen.findByText(text.refused)).toBeVisible();
  });
});

const badges = (lang: Lang) => {
  const list = screen.queryByRole("list", { name: TEXTS[lang].list });
  return list
    ? within(list)
        .getAllByRole("listitem")
        .map((item) => item.querySelector("span")!.textContent)
    : [];
};

describe.each(["fr", "en"] as const)("consent of an entry (%s)", (lang) => {
  const text = TEXTS[lang];
  const confirmButtons = () =>
    screen.queryAllByRole("button", { name: new RegExp(`^${text.confirm}`) });

  it.each([
    ["OK", text.ok, 0],
    ["NO_CONSENT", text.missing, 2],
    // Only the patient can come back.
    ["OPTED_OUT", text.optedOut, 0],
    ["NOT_PROVIDED", [], 0],
  ] as const)("is shown for each channel: %s", (status, expected, actions) => {
    renderPanel([{ smsStatus: status, emailStatus: status }], lang);
    expect(badges(lang)).toEqual(expected);
    expect(confirmButtons()).toHaveLength(actions);
  });

  it("can be confirmed afterwards", async () => {
    vi.mocked(attestWaitlistConsent).mockResolvedValue(ENTRY);
    renderPanel([{ smsStatus: "NO_CONSENT" }], lang);
    const name = `${text.confirm}, SMS, Marie Roy`;
    await userEvent.click(screen.getByRole("button", { name }));
    const group = within(screen.getByRole("group", { name }));
    const checkbox = group.getByRole("checkbox", { name: text.sms });
    expect(checkbox).toHaveFocus();
    expect(checkbox).not.toBeChecked();
    const confirm = group.getByRole("button", { name: text.confirm });
    expect(confirm).toBeDisabled();

    await userEvent.click(checkbox);
    await userEvent.click(confirm);
    const result = await screen.findByText(text.confirmed);
    expect(result).toBeVisible();
    expect(attestWaitlistConsent).toHaveBeenCalledExactlyOnceWith(1, 7, "SMS");
    expect(badges(lang)).toEqual(text.ok);
    expect(confirmButtons()).toHaveLength(0);
    expect(document.activeElement).toContainElement(result);
  });

  it("reads the list again when it can no longer be confirmed", async () => {
    vi.mocked(attestWaitlistConsent).mockRejectedValue(
      new ApiError(409, "CONFLICT", "Opted out"),
    );
    renderPanel([{ smsStatus: "NO_CONSENT" }], lang);
    await userEvent.click(confirmButtons()[0]);
    await userEvent.click(box(text.sms));
    await userEvent.click(screen.getByRole("button", { name: text.confirm }));
    const error = await screen.findByText(text.conflict);
    expect(error).toBeVisible();
    expect(document.activeElement).toContainElement(error);
    expect(onRefresh).toHaveBeenCalledTimes(1);
    expect(badges(lang)).toEqual([text.ok[0], text.missing[1]]);
  });
});

it.each([
  [404, true, /^Cette inscription est introuvable/],
  [500, false, /^Nous n'avons pas pu vérifier que le consentement/],
  [400, false, "Une erreur est survenue. Réessayez dans un instant."],
])("explains a failed confirmation (%i)", async (status, refreshed, message) => {
  vi.mocked(attestWaitlistConsent).mockRejectedValue(
    new ApiError(status, null, "Failed"),
  );
  renderPanel([{ emailStatus: "NO_CONSENT" }]);
  await userEvent.click(
    screen.getByRole("button", { name: /^Confirmer le consentement/ }),
  );
  await userEvent.click(box(TEXTS.fr.email));
  await userEvent.click(
    screen.getByRole("button", { name: "Confirmer le consentement" }),
  );
  expect(await screen.findByText(message)).toBeVisible();
  expect(onRefresh).toHaveBeenCalledTimes(refreshed ? 1 : 0);
});

it("unchecks an attestation that was closed", async () => {
  renderPanel([{ smsStatus: "NO_CONSENT" }]);
  const trigger = { name: "Confirmer le consentement, SMS, Marie Roy" };
  await userEvent.click(screen.getByRole("button", trigger));
  await userEvent.click(box(TEXTS.fr.sms));
  await userEvent.keyboard("{Escape}");
  await waitFor(() =>
    expect(screen.getByRole("button", trigger)).toHaveFocus(),
  );
  await userEvent.click(screen.getByRole("button", trigger));
  expect(box(TEXTS.fr.sms)).not.toBeChecked();
  expect(attestWaitlistConsent).not.toHaveBeenCalled();
});

it.each(["CLAIMED", "CANCELLED"] as const)(
  "has no action on a finished entry (%s)",
  (status) => {
    renderPanel([{ status, smsStatus: "NO_CONSENT" }]);
    expect(
      screen.getByText("SMS : Consentement manquant"),
    ).toBeInTheDocument();
    expect(screen.queryByText("Confirmer le consentement")).toBeNull();
  },
);

it.each([
  ["both channels", {}, ["Courriel autorisé", "SMS autorisé"]],
  ["a channel not used", { notifyChannel: "SMS" }, ["SMS autorisé"]],
  ["a missing contact", { patientPhone: null }, ["Courriel autorisé"]],
] as const)(
  "falls back to the contacts without a status: %s",
  (_, entry, expected) => {
    for (const [index, none] of [undefined, null].entries()) {
      renderPanel([
        { ...entry, id: index, smsStatus: none, emailStatus: none },
      ]);
      expect(badges("fr")).toEqual(expected);
      cleanup();
    }
  },
);

it("shows no badge for a status it does not know", () => {
  renderPanel([{ smsStatus: "PAUSED" as never }]);
  expect(badges("fr")).toEqual(["Courriel autorisé"]);
});
