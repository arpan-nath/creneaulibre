import { screen, waitFor, within } from "@testing-library/react";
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
        adminAccount: false,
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
    unavailable: ["Courriel indisponible", "SMS indisponible"],
    stopScope: "S'applique à tous les établissements CréneauLibre",
    confirm: "Confirmer le consentement",
    confirmed: "Consentement confirmé (SMS) : Marie Roy.",
    conflict: /^Ce consentement ne peut pas être confirmé/,
    conflicts: {
      CHANNEL_OPTED_OUT:
        "Ce patient s'est désinscrit de ce canal : l'établissement ne peut pas le réactiver.",
      CONTACT_NOT_PROVIDED: "Ce patient n'a pas de coordonnée pour ce canal.",
      WAITLIST_ENTRY_INELIGIBLE: "Cette inscription n'est plus active.",
    },
    unknown: ["Courriel : Statut inconnu", "SMS : Statut inconnu"],
    phoneInvalid:
      "Entrez un numéro valide, par exemple 514 555-0199, ou avec l'indicatif du pays, comme +33 1 23 45 67 89. Au Canada et aux États-Unis, l'indicatif régional et les trois chiffres suivants ne peuvent pas commencer par 0 ou 1.",
    phoneRejected:
      "Ce numéro de téléphone n'a pas été accepté. Vérifiez-le, par exemple 514 555-0199.",
    emailRejected:
      "Ce courriel n'a pas été accepté. Vérifiez-le, par exemple nom@exemple.ca.",
    emailInvalid: "Entrez un courriel valide, par exemple nom@exemple.ca.",
    storedInvalid: {
      SMS: "Le numéro de téléphone enregistré pour ce patient est invalide. Pour le corriger, retirez cette inscription, puis ajoutez de nouveau le patient.",
      EMAIL:
        "Le courriel enregistré pour ce patient est invalide. Pour le corriger, retirez cette inscription, puis ajoutez de nouveau le patient.",
    },
    invalid:
      "Certaines informations ont été refusées. Vérifiez les champs et réessayez.",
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
    unavailable: ["Email unavailable", "SMS unavailable"],
    stopScope: "Applies to all CréneauLibre businesses",
    confirm: "Confirm consent",
    confirmed: "Consent confirmed (SMS): Marie Roy.",
    conflict: /^This consent cannot be confirmed/,
    conflicts: {
      CHANNEL_OPTED_OUT:
        "This patient unsubscribed from this channel: the business cannot reactivate it.",
      CONTACT_NOT_PROVIDED:
        "This patient has no contact details for this channel.",
      WAITLIST_ENTRY_INELIGIBLE: "This registration is no longer active.",
    },
    unknown: ["Email: Status unknown", "SMS: Status unknown"],
    phoneInvalid:
      "Enter a valid number, for example 514-555-0199, or include the country code, such as +33 1 23 45 67 89. In Canada and the US, the area code and the next three digits cannot start with 0 or 1.",
    phoneRejected:
      "This phone number was not accepted. Check it, for example 514-555-0199.",
    emailRejected:
      "This email was not accepted. Check it, for example name@example.com.",
    emailInvalid: "Enter a valid email, for example name@example.com.",
    storedInvalid: {
      SMS: "The phone number on file for this patient is invalid. To correct it, remove this registration, then add the patient again.",
      EMAIL:
        "The email on file for this patient is invalid. To correct it, remove this registration, then add the patient again.",
    },
    invalid:
      "Some of the information was rejected. Check the fields and try again.",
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

  it.each(["514 055-0199", "+1 (514) 155-0199"])(
    "blocks an invalid phone number before sending: %s",
    async (number) => {
      renderPanel([], lang);
      await fillIn();
      await userEvent.selectOptions(screen.getByLabelText(text.channel), "SMS");
      await userEvent.type(phoneField(), number);
      await userEvent.click(box(text.sms));
      await submit();
      expect(await screen.findByText(text.phoneInvalid)).toBeVisible();
      expect(phoneField()).toHaveAccessibleDescription(text.phoneInvalid);
      expect(phoneField()).toHaveFocus();
      expect(createWaitlistEntry).not.toHaveBeenCalled();
    },
  );

  it("points to a phone number refused by the API", async () => {
    vi.mocked(createWaitlistEntry).mockRejectedValueOnce(
      new ApiError(
        400,
        "INVALID_CONTACT",
        "Le téléphone du patient est invalide.",
      ),
    );
    renderPanel([], lang);
    await fillIn();
    await userEvent.selectOptions(screen.getByLabelText(text.channel), "SMS");
    await userEvent.type(phoneField(), "514 555-0199");
    await userEvent.click(box(text.sms));
    await submit();
    expect(await screen.findByText(text.phoneRejected)).toBeVisible();
    expect(phoneField()).toHaveAccessibleDescription(text.phoneRejected);
    expect(phoneField()).toHaveFocus();
    expect(screen.queryByText(text.invalid)).toBeNull();

    // Nothing typed is lost, and a correction can be sent.
    expect(phoneField()).toHaveValue("514 555-0199");
    expect(box(text.sms)).toBeChecked();
    await userEvent.type(phoneField(), "{Backspace}8");
    expect(screen.queryByText(text.phoneRejected)).toBeNull();
    await submit();
    expect(await screen.findByText(text.added)).toBeVisible();
  });

  async function sendBoth(address = "marie@example.com") {
    renderPanel([], lang);
    await fillIn();
    await userEvent.type(emailField(), address);
    await userEvent.type(phoneField(), "514 555-0199");
    await userEvent.click(box(text.email));
    await userEvent.click(box(text.sms));
    await submit();
  }

  it("points to an email refused by the API", async () => {
    vi.mocked(createWaitlistEntry).mockRejectedValue(
      new ApiError(
        400,
        "INVALID_CONTACT",
        "Le courriel du patient est invalide.",
      ),
    );
    await sendBoth();
    expect(await screen.findByText(text.emailRejected)).toBeVisible();
    expect(emailField()).toHaveAccessibleDescription(text.emailRejected);
    expect(emailField()).toHaveFocus();
    expect(phoneField()).toBeValid();
    expect(screen.queryByText(text.phoneRejected)).toBeNull();
    expect(screen.queryByText(text.invalid)).toBeNull();
  });

  it("blocks an email that the API would refuse", async () => {
    await sendBoth("marie@example..com");
    expect(await screen.findByText(text.emailInvalid)).toBeVisible();
    expect(emailField()).toHaveFocus();
    expect(createWaitlistEntry).not.toHaveBeenCalled();
  });

  it("does not blame a contact for another refusal", async () => {
    vi.mocked(createWaitlistEntry).mockRejectedValue(
      new ApiError(400, "VALIDATION_ERROR", "Request failed with status 400"),
    );
    await sendBoth();
    expect(await screen.findByText(text.invalid)).toBeVisible();
    expect(emailField()).toBeValid();
    expect(phoneField()).toBeValid();
    expect(screen.queryByText(text.phoneRejected)).toBeNull();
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
    ["UNAVAILABLE", text.unavailable, 0],
    ["NOT_PROVIDED", [], 0],
  ] as const)("is shown for each channel: %s", (status, expected, actions) => {
    renderPanel([{ smsStatus: status, emailStatus: status }], lang);
    expect(badges(lang)).toEqual(expected);
    expect(confirmButtons()).toHaveLength(actions);
  });

  it("says that STOP applies to every clinic", () => {
    renderPanel([{ smsStatus: "OPTED_OUT", emailStatus: "OPTED_OUT" }], lang);
    // Only once: not for the email.
    expect(screen.getByText(text.stopScope)).toBeVisible();
    expect(screen.getByText(text.optedOut[1])).toHaveAccessibleDescription(
      text.stopScope,
    );
    expect(screen.getByText(text.optedOut[0])).not.toHaveAttribute(
      "aria-describedby",
    );
  });

  it.each([
    ["SMS", { smsStatus: "UNAVAILABLE" }, [text.ok[0], text.unavailable[1]]],
    ["EMAIL", { emailStatus: "UNAVAILABLE" }, [text.unavailable[0], text.ok[1]]],
  ] as const)(
    "gives no reason and no action when unavailable: %s",
    (channel, status, expected) => {
      renderPanel([status], lang);
      expect(badges(lang)).toEqual(expected);
      expect(confirmButtons()).toHaveLength(0);
      expect(screen.queryByText(text.stopScope)).toBeNull();

      const label = text.unavailable[channel === "SMS" ? 1 : 0];
      const item = screen.getByText(label).closest("li")!;
      // Nothing but the badge, for a screen reader or on hover either.
      expect(item).toHaveTextContent(new RegExp(`^${label}$`));
      for (const element of [item, ...item.querySelectorAll("*")]) {
        expect(
          element.getAttributeNames().filter((name) => name !== "class"),
        ).toEqual([]);
      }
      // The attributes of the whole entry are read too.
      expect(item.parentElement!.closest("li")!.outerHTML).not.toMatch(
        /STOP|21610|cliniques|clinics|autre clinique|another clinic|établissements|businesses|autre établissement|another business/i,
      );
    },
  );

  it.each([
    "OK",
    "NO_CONSENT",
    "UNAVAILABLE",
    "NOT_PROVIDED",
    null,
  ] as const)(
    "does not mention every clinic for an email opt-out and the SMS status %s",
    (smsStatus) => {
      renderPanel([{ smsStatus, emailStatus: "OPTED_OUT" }], lang);
      expect(screen.getByText(text.optedOut[0])).toBeVisible();
      expect(screen.queryByText(text.stopScope)).toBeNull();
    },
  );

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

  it.each([
    "CHANNEL_OPTED_OUT",
    "CONTACT_NOT_PROVIDED",
    "WAITLIST_ENTRY_INELIGIBLE",
  ] as const)("says why it cannot be confirmed: %s", async (code) => {
    vi.mocked(attestWaitlistConsent).mockRejectedValue(
      new ApiError(409, code, "Refused"),
    );
    renderPanel([{ smsStatus: "NO_CONSENT" }], lang);
    await userEvent.click(confirmButtons()[0]);
    await userEvent.click(box(text.sms));
    await userEvent.click(screen.getByRole("button", { name: text.confirm }));
    expect(await screen.findByText(text.conflicts[code])).toBeVisible();
    expect(screen.queryByText(text.conflict)).toBeNull();
    expect(onRefresh).toHaveBeenCalledTimes(1);
  });

  it("stops offering SMS when the number became unavailable", async () => {
    vi.mocked(attestWaitlistConsent).mockRejectedValue(
      new ApiError(
        409,
        "CHANNEL_UNAVAILABLE",
        "Ce canal n'est pas disponible pour cette inscription.",
      ),
    );
    renderPanel([{ smsStatus: "NO_CONSENT", emailStatus: "NO_CONSENT" }], lang);
    const list = screen.getByRole("list", { name: text.list });
    const smsItem = within(list)
      .getByText(text.missing[1])
      .closest("li")!;
    await userEvent.click(within(smsItem).getByRole("button"));
    await userEvent.click(box(text.sms));
    await userEvent.click(screen.getByRole("button", { name: text.confirm }));

    const message =
      lang === "fr"
        ? "Les SMS ne sont pas disponibles pour ce numéro."
        : "SMS isn't available for this number.";
    const error = await screen.findByText(message);
    expect(error).toBeVisible();
    expect(screen.queryByText(text.conflict)).toBeNull();
    expect(onRefresh).toHaveBeenCalledTimes(1);
    expect(attestWaitlistConsent).toHaveBeenCalledExactlyOnceWith(1, 7, "SMS");

    // The refresh of this test brings nothing: the entry itself was updated.
    expect(badges(lang)).toEqual([text.missing[0], text.unavailable[1]]);
    const remaining = confirmButtons();
    expect(remaining).toHaveLength(1);
    expect(remaining[0].closest("li")).toHaveTextContent(text.missing[0]);
    const entry = error.closest("li")!;
    expect(entry).not.toHaveTextContent(
      /STOP|21610|désinscrit|unsubscribed|autre clinique|another clinic|établissements|businesses|autre établissement|another business/i,
    );
    expect(screen.queryByText(text.stopScope)).toBeNull();
  });

  it.each(["SMS", "EMAIL"] as const)(
    "says that the contact on file is invalid: %s",
    async (channel) => {
      vi.mocked(attestWaitlistConsent).mockRejectedValue(
        // The channel is known: the message does not matter.
        new ApiError(400, "INVALID_CONTACT", "Request failed with status 400"),
      );
      const sms = channel === "SMS";
      renderPanel([{ [sms ? "smsStatus" : "emailStatus"]: "NO_CONSENT" }], lang);
      await userEvent.click(confirmButtons()[0]);
      await userEvent.click(box(sms ? text.sms : text.email));
      await userEvent.click(screen.getByRole("button", { name: text.confirm }));
      const error = await screen.findByText(text.storedInvalid[channel]);
      expect(error).toBeVisible();
      expect(document.activeElement).toContainElement(error);
      expect(error.closest("li")).toHaveTextContent("Marie Roy");
      expect(onRefresh).not.toHaveBeenCalled();
    },
  );

  it.each([undefined, null, "PAUSED" as never])(
    "is unknown, with nothing to confirm, for the status %s",
    (status) => {
      renderPanel([{ smsStatus: status, emailStatus: status }], lang);
      expect(badges(lang)).toEqual(text.unknown);
      expect(confirmButtons()).toHaveLength(0);
    },
  );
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

it("shows no badge without a status for a missing contact", () => {
  renderPanel([{ patientPhone: null, smsStatus: null, emailStatus: null }]);
  expect(badges("fr")).toEqual(["Courriel : Statut inconnu"]);
});

it("keeps the known status next to an unknown one", () => {
  renderPanel([{ smsStatus: "PAUSED" as never }]);
  expect(badges("fr")).toEqual(["Courriel autorisé", "SMS : Statut inconnu"]);
});
