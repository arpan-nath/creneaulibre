import { fireEvent, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, expect, it, vi } from "vitest";
import { getPublicClinic } from "@/lib/api";
import { renderInLanguage } from "@/test/renderInLanguage";
import { PublicWaitlistForm } from "./PublicWaitlistForm";

vi.mock("@/lib/api", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/api")>()),
  getPublicClinic: vi.fn(),
}));

beforeEach(() => {
  vi.mocked(getPublicClinic).mockResolvedValue({
    clinicName: "Clinique Test",
    clinicSlug: "clinique-test",
    services: [{ id: 1, name: "Nettoyage", durationMinutes: 30 }],
  });
});

it.each([
  {
    lang: "fr",
    consent:
      "J'autorise Clinique Test à m'envoyer des alertes par SMS ou courriel quand un créneau se libère. Répondez STOP pour vous désinscrire. Consultez notre politique de confidentialité (nouvel onglet).",
    // Testing Library drops the space before the visually hidden text.
    link: /^politique de confidentialité ?\(nouvel onglet\)$/,
  },
  {
    lang: "en",
    consent:
      "I authorize Clinique Test to send me alerts by text message or email when a slot opens up. Reply STOP to unsubscribe. See our privacy policy (new tab).",
    link: /^privacy policy ?\(new tab\)$/,
  },
] as const)(
  "links to the privacy policy from the consent ($lang)",
  async ({ lang, consent, link: linkName }) => {
    const user = userEvent.setup();
    renderInLanguage(lang, <PublicWaitlistForm clinicSlug="clinique-test" />);

    const checkbox = await screen.findByRole("checkbox");
    const label = checkbox.closest("label")!;
    expect(label).toHaveTextContent(consent);
    const link = within(label).getByRole("link", { name: linkName });
    expect(link).toHaveAttribute("href", "/privacy");
    expect(link).toHaveAttribute("target", "_blank");
    expect(link).toHaveAttribute("rel", "noopener noreferrer");

    // user-event always forwards a click in a label to its control; browsers do
    // not when it lands on a link. fireEvent leaves that to the DOM.
    fireEvent.click(link);
    expect(checkbox).not.toBeChecked();
    await user.click(within(label).getByText(/STOP/));
    expect(checkbox).toBeChecked();
  },
);
