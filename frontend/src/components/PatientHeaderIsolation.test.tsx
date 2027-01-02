import {
  fireEvent,
  render,
  screen,
  waitFor,
  act,
} from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import PatientLayout from "@/app/(patient)/layout";
import { LanguageProvider } from "@/i18n/LanguageProvider";
import {
  ApiError,
  getPublicClinic,
  getPublicOffer,
  getUnsubscribe,
  joinPublicWaitlist,
  unsubscribeEmail,
} from "@/lib/api";
import { Activity, type ReactNode } from "react";
import { ClaimOffer } from "./ClaimOffer";
import { PublicWaitlistForm } from "./PublicWaitlistForm";
import { Unsubscribe } from "./Unsubscribe";

vi.mock("@/lib/api", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/api")>()),
  getPublicClinic: vi.fn(),
  getPublicOffer: vi.fn(),
  getUnsubscribe: vi.fn(),
  joinPublicWaitlist: vi.fn(),
  unsubscribeEmail: vi.fn(),
}));

const PREVIOUS = "Salon Précédent Fictif";

beforeEach(() => {
  vi.resetAllMocks();
});
function tree(child: ReactNode) {
  return (
    <LanguageProvider>
      <PatientLayout>{child}</PatientLayout>
    </LanguageProvider>
  );
}

async function expectPrevious() {
  await waitFor(() =>
    expect(screen.getByRole("banner").textContent).toContain(PREVIOUS),
  );
}

async function expectCleared() {
  await waitFor(() => {
    expect(screen.getByRole("banner").textContent).not.toContain(PREVIOUS);
    expect(screen.getByRole("banner").textContent).toContain("CréneauLibre");
  });
  expect(screen.queryByText(PREVIOUS)).toBeNull();
}

type Page = "claim" | "waitlist" | "unsubscribe";

function page(kind: Page, token: string, keyed = true) {
  const key = keyed ? token : undefined;
  switch (kind) {
    case "claim":
      return tree(<ClaimOffer key={key} token={token} />);
    case "waitlist":
      return tree(<PublicWaitlistForm key={key} clinicSlug={token} />);
    case "unsubscribe":
      return tree(<Unsubscribe key={key} token={token} />);
  }
}

const offer = (clinicName: string) => ({
  token: "first",
  status: "PENDING" as const,
  expiresAt: new Date(Date.now() + 3_600_000).toISOString(),
  clinicName,
  serviceName: "Coupe",
  practitionerName: "Alex Test",
  startsAt: new Date(Date.now() + 7_200_000).toISOString(),
  endsAt: new Date(Date.now() + 9_000_000).toISOString(),
});

function firstPage(clinicName = PREVIOUS) {
  vi.mocked(getPublicOffer).mockResolvedValue(offer(clinicName));
  vi.mocked(getPublicClinic).mockResolvedValue({
    clinicName,
    clinicSlug: "first",
    services: [{ id: 1, name: "Coupe", durationMinutes: 30 }],
  });
  vi.mocked(getUnsubscribe).mockResolvedValue({
    clinicName,
    emailUnsubscribed: false,
  });
}

function secondPage(kind: Page, mode: "pending" | "unnamed" | "notFound") {
  const pending = () => new Promise<never>(() => {});
  const missing = () => Promise.reject(new ApiError(404, null, "Not found"));
  if (kind === "claim") {
    vi.mocked(getPublicOffer).mockImplementation(() =>
      mode === "pending"
        ? pending()
        : mode === "notFound"
          ? missing()
          : Promise.resolve(offer("")),
    );
  } else if (kind === "waitlist") {
    vi.mocked(getPublicClinic).mockImplementation(() =>
      mode === "pending"
        ? pending()
        : mode === "notFound"
          ? missing()
          : Promise.resolve({
              clinicName: "",
              clinicSlug: "second",
              services: [],
            }),
    );
  } else {
    vi.mocked(getUnsubscribe).mockImplementation(() =>
      mode === "pending"
        ? pending()
        : mode === "notFound"
          ? missing()
          : Promise.resolve({
              code: "UNSUBSCRIBE_RECORDED_PENDING" as const,
              message: "Pending",
            }),
    );
  }
}

describe.each(["claim", "waitlist", "unsubscribe"] as const)(
  "%s header isolation",
  (kind) => {
    it.each(["pending", "unnamed", "notFound"] as const)(
      "does not keep the previous business when the next page is %s",
      async (mode) => {
        firstPage();
        const view = render(page(kind, "first"));
        await expectPrevious();
        secondPage(kind, mode);
        view.rerender(page(kind, "second"));
        await expectCleared();
      },
    );
  },
);

it("does not carry a business from one patient page to another", async () => {
  firstPage();
  const view = render(page("unsubscribe", "first"));
  await expectPrevious();
  secondPage("claim", "pending");
  view.rerender(page("claim", "second"));
  await expectCleared();
  view.unmount();
});

it("clears the header when the waitlist reloads into a not-found page", async () => {
  firstPage();
  render(page("waitlist", "first"));
  await expectPrevious();
  vi.mocked(joinPublicWaitlist).mockRejectedValue(
    new ApiError(404, null, "Not found"),
  );
  fireEvent.change(screen.getByLabelText("Nom complet"), {
    target: { value: "Marie Roy" },
  });
  fireEvent.click(screen.getByRole("radio", { name: "Courriel" }));
  fireEvent.change(screen.getByRole("textbox", { name: "Courriel" }), {
    target: { value: "marie@example.com" },
  });
  fireEvent.click(screen.getByRole("checkbox"));
  fireEvent.click(
    screen.getByRole("button", { name: "M'inscrire à la liste d'attente" }),
  );
  const reload = await screen.findByRole("button", {
    name: "Recharger la page",
  });
  secondPage("waitlist", "notFound");
  fireEvent.click(reload);
  await screen.findByRole("heading", { name: "Établissement introuvable" });
  await expectCleared();
});

it("clears the header when unsubscribing ends on a not-found page", async () => {
  firstPage();
  render(page("unsubscribe", "first"));
  await expectPrevious();
  vi.mocked(unsubscribeEmail).mockRejectedValue(
    new ApiError(404, null, "Not found"),
  );
  fireEvent.click(
    screen.getByRole("button", { name: "Confirmer la désinscription" }),
  );
  await screen.findByRole("heading", { name: "Lien non valide" });
  await expectCleared();
});

it.each(["notFound", "unavailable", "unnamed"] as const)(
  "clears the claim header when the restored page is %s",
  async (mode) => {
    firstPage();
    const claim = (visible: boolean) =>
      tree(
        <Activity mode={visible ? "visible" : "hidden"}>
          <ClaimOffer token="first" />
        </Activity>,
      );
    const view = render(claim(true));
    await expectPrevious();
    view.rerender(claim(false));
    if (mode === "notFound") secondPage("claim", "notFound");
    else if (mode === "unnamed") secondPage("claim", "unnamed");
    else
      vi.mocked(getPublicOffer).mockRejectedValue(
        new ApiError(500, null, "Unavailable"),
      );
    view.rerender(claim(true));
    await act(async () => {});
    await expectCleared();
  },
);

it.each([
  ["rate limited", 429, null],
  ["service busy", 503, "SERVICE_BUSY"],
] as const)(
  "keeps the same claim header when restoring the page is %s",
  async (_, status, code) => {
    firstPage();
    const claim = (visible: boolean) =>
      tree(
        <Activity mode={visible ? "visible" : "hidden"}>
          <ClaimOffer token="first" />
        </Activity>,
      );
    const view = render(claim(true));
    await expectPrevious();
    view.rerender(claim(false));
    vi.mocked(getPublicOffer).mockRejectedValue(
      new ApiError(status, code, "Temporary failure"),
    );
    view.rerender(claim(true));
    await act(async () => {});
    expect(screen.getByRole("alert")).toHaveTextContent(/\S/);
    await expectPrevious();
  },
);

it("publishes the clinic name for a claimed offer only while the page is mounted", async () => {
  vi.mocked(getPublicOffer).mockResolvedValue({
    ...offer(PREVIOUS),
    status: "CLAIMED",
  });
  const view = render(page("claim", "first"));
  await expectPrevious();
  view.rerender(tree(null));
  await expectCleared();
});
