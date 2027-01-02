import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, expect, it, vi } from "vitest";
import DashboardLayout from "@/app/(site)/dashboard/layout";
import DashboardPage from "@/app/(site)/dashboard/page";
import type { Lang } from "@/i18n/dictionaries";
import {
  getBilling,
  getServices,
  listSlots,
  listWaitlist,
  updateService,
} from "@/lib/api";
import { useSession } from "@/lib/session";
import { currentUrl, goBack, visit } from "@/test/navigation";
import { renderInLanguage } from "@/test/renderInLanguage";
import type { WaitlistStatus } from "@/types/api";

vi.mock("next/navigation", () => import("@/test/navigation"));
vi.mock("next/link", () => import("@/test/navigation"));
vi.mock("@/lib/session", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/session")>()),
  useSession: vi.fn(),
}));
vi.mock("@/lib/api", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/api")>()),
  getBilling: vi.fn(),
  getServices: vi.fn(),
  listSlots: vi.fn(),
  listWaitlist: vi.fn(),
  updateService: vi.fn(),
}));

const STATUSES: WaitlistStatus[] = [
  "WAITING",
  "NOTIFIED",
  "CLAIMED",
  "CANCELLED",
];

beforeEach(() => {
  vi.clearAllMocks();
  vi.mocked(useSession).mockReturnValue({
    status: "authenticated",
    epoch: 1,
    session: {
      clinicId: 1,
      clinicSlug: "clinique-test",
      clinicName: "Clinique Test",
      email: "test@example.com",
      role: "OWNER",
      subscriptionPlan: "SOLO",
      subscriptionStatus: "ACTIVE",
      trialEndsAt: null,
      adminAccount: false,
      address: null,
      phone: null,
    },
  });
  vi.mocked(getBilling).mockReturnValue(new Promise(() => {}));
  vi.mocked(getServices).mockResolvedValue([
    { id: 1, clinicId: 1, name: "Nettoyage", durationMinutes: 30 },
  ]);
  vi.mocked(listSlots).mockResolvedValue([]);
  vi.mocked(listWaitlist).mockResolvedValue(
    STATUSES.map((status, id) => ({
      id,
      clinicId: 1,
      serviceId: 1,
      patientName: `Patient ${id}`,
      patientEmail: "patient@example.com",
      patientPhone: null,
      notifyChannel: "EMAIL",
      status,
      createdAt: "2026-12-20T15:00:00Z",
    })),
  );
});

async function renderDashboard(url: string, lang: Lang = "fr") {
  visit(url);
  renderInLanguage(
    lang,
    <DashboardLayout>
      <DashboardPage />
    </DashboardLayout>,
  );
  // The lists are read whatever the view.
  await screen.findAllByRole(
    "link",
    { name: lang === "fr" ? /2 en attente/ : /2 waiting/ },
    // The default of 1 s can be too short on a busy machine.
    { timeout: 4_000 },
  );
}

const sidebar = () =>
  within(screen.getByRole("navigation", { name: "Pages de l'établissement" }));
const title = () => screen.getByRole("heading", { level: 1 }).textContent;
const QR_FR = { name: "Vos clients s'inscrivent eux-mêmes" };

it("starts with the slots, without the QR code", async () => {
  await renderDashboard("/dashboard");
  expect(title()).toBe("Horaire");
  expect(screen.getByRole("group", { name: "Choisir un jour" })).toBeVisible();
  expect(
    screen.getByRole("button", { name: "Ajouter un créneau" }),
  ).toBeVisible();
  expect(screen.queryByRole("region", QR_FR)).toBeNull();
  expect(screen.queryByRole("tablist")).toBeNull();
});

it("has the QR code below the waitlist", async () => {
  await renderDashboard("/dashboard?tab=waitlist");
  expect(title()).toBe("Liste d'attente");
  const list = screen.getByRole("heading", { name: "Personnes inscrites" });
  const qr = screen.getByRole("region", QR_FR);
  expect(list).toBeVisible();
  expect(
    list.compareDocumentPosition(qr) & Node.DOCUMENT_POSITION_FOLLOWING,
  ).toBeTruthy();
  for (const name of [
    /^Copier le lien/,
    "Imprimer l'affiche comptoir",
    "Télécharger SVG",
    "Télécharger PNG",
  ]) {
    expect(within(qr).getByRole("button", { name })).toBeVisible();
  }
});

it.each([
  ["fr", "Code QR", "Vos clients s'inscrivent eux-mêmes"],
  ["en", "QR Code", "Your clients sign themselves up"],
] as const)("has a view for the QR code alone (%s)", async (lang, h1, name) => {
  await renderDashboard("/dashboard?tab=qr", lang);
  expect(title()).toBe(h1);
  expect(screen.getByRole("region", { name })).toBeVisible();
  // Only the title and the card: no list, no form.
  expect(screen.getAllByRole("heading")).toHaveLength(2);
});

it.each(["", "?tab=waitlist", "?tab=services", "?tab=qr"])(
  "always has the poster, the only printed content (/dashboard%s)",
  async (query) => {
    await renderDashboard(`/dashboard${query}`);
    const poster = await waitFor(() => {
      const element = document.querySelector(".counter-poster");
      expect(element).not.toBeNull();
      return element!;
    });
    expect(poster).toHaveTextContent("Clinique Test");
    expect(poster.closest(".print\\:hidden, [hidden]")).toBeNull();
    for (const element of [
      screen.getByRole("heading", { level: 1 }),
      ...screen.getAllByRole("navigation"),
    ]) {
      expect(element.closest(".print\\:hidden")).not.toBeNull();
    }
  },
);

it("keeps the view in the URL, and what was typed in the others", async () => {
  await renderDashboard("/dashboard");
  await userEvent.click(
    screen.getByRole("button", { name: "Ajouter un créneau" }),
  );
  await userEvent.type(screen.getByLabelText(/Praticien/), "Dre Lavoie");

  await userEvent.click(sidebar().getByRole("link", { name: /Liste d'attente/ }));
  expect(currentUrl()).toBe("/dashboard?tab=waitlist");
  expect(title()).toBe("Liste d'attente");
  expect(screen.getByLabelText(/Praticien/)).not.toBeVisible();

  await userEvent.click(sidebar().getByRole("link", { name: "Services" }));
  expect(currentUrl()).toBe("/dashboard?tab=services");
  expect(title()).toBe("Services");

  goBack();
  expect(title()).toBe("Liste d'attente");
  goBack();
  expect(currentUrl()).toBe("/dashboard");
  expect(screen.getByLabelText(/Praticien/)).toBeVisible();
  expect(screen.getByLabelText(/Praticien/)).toHaveValue("Dre Lavoie");
  // Changing views reads nothing again.
  expect(listWaitlist).toHaveBeenCalledTimes(1);
});

it("falls back to the schedule on an unknown tab", async () => {
  await renderDashboard("/dashboard?tab=unknown");
  expect(title()).toBe("Horaire");
});

it("separates who is waiting from the finished registrations", async () => {
  await renderDashboard("/dashboard?tab=waitlist");
  const finished = screen
    .getByText("Inscriptions terminées (2)")
    .closest("details")!;
  expect(finished).not.toHaveAttribute("open");
  expect(finished).toHaveTextContent("Patient 2");
  expect(finished).toHaveTextContent("Patient 3");
  expect(finished).not.toHaveTextContent("Patient 0");
  expect(finished).not.toHaveTextContent("Patient 1");
});

const guide = () =>
  screen.queryByRole("region", { name: "Pour bien commencer" });

it("guides a new clinic, and checks off what is done", async () => {
  await renderDashboard("/dashboard");
  const steps = within(guide()!);
  // People are already waiting; no price and no slot yet.
  expect(
    steps.getAllByRole("heading", { level: 3 }).map((h) => h.textContent),
  ).toEqual([
    "Indiquez vos services et leur prix, À faire",
    "Invitez vos clients à s'inscrire, Terminé",
    "Ajoutez vos rendez-vous, À faire",
  ]);
  await userEvent.click(steps.getByRole("link", { name: "Voir mes services" }));
  expect(currentUrl()).toBe("/dashboard?tab=services");
});

it("leaves the guide out once people and slots are there", async () => {
  vi.mocked(listSlots).mockResolvedValue([
    {
      id: 1,
      clinicId: 1,
      serviceId: 1,
      practitionerName: "Dre Lavoie",
      startsAt: "2026-12-29T14:00:00Z",
      endsAt: "2026-12-29T14:30:00Z",
      status: "BOOKED",
    },
  ]);
  await renderDashboard("/dashboard");
  expect(guide()).toBeNull();
});

it("edits a service in place", async () => {
  const updated = {
    id: 1,
    clinicId: 1,
    name: "Nettoyage",
    durationMinutes: 45,
    priceCents: 8550,
  };
  vi.mocked(updateService).mockResolvedValue(updated);
  await renderDashboard("/dashboard?tab=services");
  const edit = { name: "Modifier, Nettoyage" };

  await userEvent.click(screen.getByRole("button", edit));
  const item = screen.getAllByLabelText("Nom du service")[0];
  expect(item).toHaveFocus();
  expect(item).toHaveValue("Nettoyage");
  const [duration] = screen.getAllByLabelText("Durée en minutes");
  await userEvent.clear(duration);
  await userEvent.type(duration, "45");
  await userEvent.type(screen.getAllByLabelText(/^Prix/)[0], "85,50");
  await userEvent.click(
    within(item.closest("form")!).getByRole("button", { name: "Enregistrer" }),
  );

  expect(await screen.findByText("Le service est modifié.")).toBeVisible();
  expect(updateService).toHaveBeenCalledWith(1, 1, {
    name: "Nettoyage",
    durationMinutes: 45,
    priceCents: 8550,
  });
  expect(screen.getByRole("button", edit)).toHaveFocus();
  expect(screen.getByText("45 min")).toBeVisible();
  expect(screen.getByText(/^85,50/)).toBeVisible();

  // Closing without saving sends nothing.
  await userEvent.click(screen.getByRole("button", edit));
  await userEvent.click(
    screen.getByRole("button", { name: "Fermer sans modifier" }),
  );
  expect(updateService).toHaveBeenCalledTimes(1);
  expect(screen.getByRole("button", edit)).toHaveFocus();
});
