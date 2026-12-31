import { fireEvent, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError, getPublicClinic, joinPublicWaitlist } from "@/lib/api";
import { renderInLanguage } from "@/test/renderInLanguage";
import { PublicWaitlistForm } from "./PublicWaitlistForm";

vi.mock("@/lib/api", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/api")>()),
  getPublicClinic: vi.fn(),
  joinPublicWaitlist: vi.fn(),
}));

beforeEach(() => {
  vi.clearAllMocks();
  vi.mocked(getPublicClinic).mockResolvedValue({
    clinicName: "Clinique Test",
    clinicSlug: "clinique-test",
    services: [{ id: 1, name: "Nettoyage", durationMinutes: 30 }],
  });
  vi.mocked(joinPublicWaitlist).mockResolvedValue({
    id: 1,
    clinicName: "Clinique Test",
    serviceName: "Nettoyage",
    notifyChannel: "BOTH",
    status: "WAITING",
  });
});

const TEXTS = {
  fr: {
    sms: "J'accepte de recevoir des alertes de Clinique Test par SMS quand un créneau se libère. Je peux me désinscrire à tout moment en répondant STOP.",
    email:
      "J'accepte de recevoir des alertes de Clinique Test par courriel quand un créneau se libère. Chaque courriel contient un lien de désinscription.",
    channels: ["Courriel", "SMS", "Courriel et SMS"],
    // Testing Library drops the space before the visually hidden text.
    link: /^politique de confidentialité ?\(nouvel onglet\)$/,
    name: "Nom complet",
    phone: "Téléphone",
    submit: "M'inscrire à la liste d'attente",
    required: "Cochez cette case pour que la clinique puisse vous prévenir.",
    joined: "Vous êtes sur la liste d'attente",
    phoneInvalid:
      "Entrez un numéro valide, par exemple 514 555-0199, ou avec l'indicatif du pays, comme +33 1 23 45 67 89. Au Canada et aux États-Unis, l'indicatif régional et les trois chiffres suivants ne peuvent pas commencer par 0 ou 1.",
    phoneRejected:
      "Ce numéro de téléphone n'a pas été accepté. Vérifiez-le, par exemple 514 555-0199.",
  },
  en: {
    sms: "I agree to receive alerts from Clinique Test by text message (SMS) when a slot opens up. I can unsubscribe at any time by replying STOP.",
    email:
      "I agree to receive alerts from Clinique Test by email when a slot opens up. Each email contains an unsubscribe link.",
    channels: ["Email", "Text message", "Email and text message"],
    link: /^privacy policy ?\(new tab\)$/,
    name: "Full name",
    phone: "Phone",
    submit: "Join the waitlist",
    required: "Check this box so the clinic can notify you.",
    joined: "You are on the waitlist",
    phoneInvalid:
      "Enter a valid number, for example 514-555-0199, or include the country code, such as +33 1 23 45 67 89. In Canada and the US, the area code and the next three digits cannot start with 0 or 1.",
    phoneRejected:
      "This phone number was not accepted. Check it, for example 514-555-0199.",
  },
} as const;

describe.each(["fr", "en"] as const)("consent (%s)", (lang) => {
  const text = TEXTS[lang];
  const box = (name: string) => screen.getByRole("checkbox", { name });
  const pick = (index: number) =>
    userEvent.click(screen.getByRole("radio", { name: text.channels[index] }));
  const submit = () =>
    userEvent.click(screen.getByRole("button", { name: text.submit }));

  beforeEach(async () => {
    renderInLanguage(lang, <PublicWaitlistForm clinicSlug="clinique-test" />);
    await screen.findByRole("button", { name: text.submit });
  });

  it("is asked for each channel in use, and never given in advance", async () => {
    for (const [index, names] of [
      [0, [text.email]],
      [1, [text.sms]],
      [2, [text.email, text.sms]],
    ] as const) {
      await pick(index);
      expect(screen.getAllByRole("checkbox")).toHaveLength(names.length);
      for (const name of names) expect(box(name)).not.toBeChecked();
    }
  });

  it("links once to the privacy policy, without checking anything", async () => {
    await pick(2);
    const link = screen.getByRole("link", { name: text.link });
    expect(link).toHaveAttribute("href", "/privacy");
    expect(link).toHaveAttribute("target", "_blank");
    expect(link).toHaveAttribute("rel", "noopener noreferrer");
    fireEvent.click(link);
    expect(box(text.email)).not.toBeChecked();
    expect(box(text.sms)).not.toBeChecked();
  });

  it("is required for every channel before sending", async () => {
    await pick(2);
    await userEvent.type(screen.getByLabelText(text.name), "Marie Roy");
    await userEvent.type(
      screen.getByRole("textbox", { name: text.channels[0] }),
      "marie@example.com",
    );
    await userEvent.type(screen.getByLabelText(text.phone), "514 555-0199");
    await submit();
    expect(screen.getAllByText(text.required)).toHaveLength(2);
    expect(box(text.email)).toHaveFocus();

    await userEvent.click(box(text.email));
    await submit();
    expect(box(text.sms)).toHaveFocus();
    expect(box(text.sms)).toHaveAccessibleDescription(text.required);
    expect(joinPublicWaitlist).not.toHaveBeenCalled();

    await userEvent.click(box(text.sms));
    await submit();
    expect(await screen.findByText(text.joined)).toBeVisible();
    expect(joinPublicWaitlist).toHaveBeenCalledExactlyOnceWith(
      "clinique-test",
      {
        serviceId: 1,
        patientName: "Marie Roy",
        notifyChannel: "BOTH",
        patientEmail: "marie@example.com",
        patientPhone: "+15145550199",
        consent: true,
      },
    );
  });

  it.each(["514 055-0199", "+1 (514) 155-0199"])(
    "blocks an invalid phone number before sending: %s",
    async (number) => {
      await pick(1);
      await userEvent.type(screen.getByLabelText(text.name), "Marie Roy");
      const phone = screen.getByLabelText(text.phone);
      await userEvent.type(phone, number);
      await userEvent.click(box(text.sms));
      await submit();
      expect(await screen.findByText(text.phoneInvalid)).toBeVisible();
      expect(phone).toHaveAccessibleDescription(text.phoneInvalid);
      expect(phone).toHaveFocus();
      expect(joinPublicWaitlist).not.toHaveBeenCalled();
    },
  );

  it("points to a phone number refused by the API", async () => {
    vi.mocked(joinPublicWaitlist).mockRejectedValue(
      new ApiError(
        400,
        "VALIDATION_ERROR",
        "Requête invalide : le téléphone du patient est invalide.",
      ),
    );
    await pick(1);
    await userEvent.type(screen.getByLabelText(text.name), "Marie Roy");
    const phone = screen.getByLabelText(text.phone);
    await userEvent.type(phone, "514 555-0199");
    await userEvent.click(box(text.sms));
    await submit();
    expect(await screen.findByText(text.phoneRejected)).toBeVisible();
    expect(phone).toHaveAccessibleDescription(text.phoneRejected);
    expect(phone).toHaveFocus();
  });

  it("has to be given again for a channel that was dropped", async () => {
    await pick(2);
    await userEvent.click(box(text.email));
    await userEvent.click(box(text.sms));
    await pick(0);
    expect(box(text.email)).toBeChecked();
    await pick(2);
    expect(box(text.email)).toBeChecked();
    expect(box(text.sms)).not.toBeChecked();
  });
});
