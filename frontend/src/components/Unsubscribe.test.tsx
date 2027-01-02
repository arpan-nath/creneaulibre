import { act, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import PatientLayout from "@/app/(patient)/layout";
import { metadata } from "@/app/(patient)/unsubscribe/[token]/page";
import { ApiError, getUnsubscribe, unsubscribeEmail } from "@/lib/api";
import { renderInLanguage } from "@/test/renderInLanguage";
import { Unsubscribe } from "./Unsubscribe";

vi.mock("@/lib/api", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/api")>()),
  getUnsubscribe: vi.fn(),
  unsubscribeEmail: vi.fn(),
}));

const TOKEN = "jeton/1";
const SUBSCRIBED = { clinicName: "Clinique Test", emailUnsubscribed: false };
const UNSUBSCRIBED = { ...SUBSCRIBED, emailUnsubscribed: true };
const NOT_FOUND = new ApiError(404, "NOT_FOUND", "Unknown token");
const OFFLINE = new ApiError(0, null, "Network error");

const TEXTS = {
  fr: {
    loading: "Chargement de votre désinscription…",
    title: "Se désinscrire des courriels de Clinique Test ?",
    text: "Vous ne recevrez plus de courriels de Clinique Test au sujet des places libérées.",
    submit: "Confirmer la désinscription",
    submitting: "Désinscription en cours…",
    done: "Vous êtes désinscrit des courriels de Clinique Test.",
    notFound: "Ce lien de désinscription n'est pas valide ou a expiré.",
    loadError:
      "Impossible d'afficher cette page. Vérifiez votre connexion et réessayez.",
    submitError:
      "Nous n'avons pas pu confirmer votre désinscription. Vérifiez votre connexion et réessayez.",
    retry: "Réessayer",
  },
  en: {
    loading: "Loading your unsubscribe request…",
    title: "Unsubscribe from emails from Clinique Test?",
    text: "You will no longer receive emails from Clinique Test about freed-up slots.",
    submit: "Confirm unsubscription",
    submitting: "Unsubscribing…",
    done: "You are unsubscribed from emails from Clinique Test.",
    notFound: "This unsubscribe link is not valid or has expired.",
    loadError:
      "We could not display this page. Check your connection and try again.",
    submitError:
      "We could not confirm that you are unsubscribed. Check your connection and try again.",
    retry: "Try again",
  },
} as const;

beforeEach(() => {
  vi.mocked(getUnsubscribe).mockReset().mockResolvedValue(SUBSCRIBED);
  vi.mocked(unsubscribeEmail).mockReset().mockResolvedValue(UNSUBSCRIBED);
});

it("is not indexed", () => {
  expect(metadata.robots).toEqual({ index: false, follow: false });
});

it("is described as being about one clinic", () => {
  expect(metadata.description).toBe(
    "Ne plus recevoir de courriels de votre établissement au sujet des places libérées.",
  );
});

describe.each(["fr", "en"] as const)("unsubscribe page (%s)", (lang) => {
  const text = TEXTS[lang];
  const open = () =>
    renderInLanguage(lang, <Unsubscribe token={TOKEN} />, PatientLayout);
  const click = async (name: string) =>
    userEvent.click(await screen.findByRole("button", { name }));
  const title = (name: string) =>
    screen.findByRole("heading", { level: 1, name });

  it("changes nothing until the patient confirms", async () => {
    const post = Promise.withResolvers<typeof UNSUBSCRIBED>();
    vi.mocked(unsubscribeEmail).mockReturnValue(post.promise);
    open();
    expect(screen.getByText(text.loading)).toBeVisible();
    expect(await title(text.title)).toBeVisible();
    expect(screen.getByText(text.text)).toBeVisible();
    expect(getUnsubscribe).toHaveBeenCalledWith(TOKEN, expect.any(AbortSignal));
    expect(unsubscribeEmail).not.toHaveBeenCalled();
    // Nothing leads to the clinic space.
    expect(screen.queryByRole("link", { name: /clini|établissement|business|Espace professionnel/i })).toBeNull();

    await click(text.submit);
    expect(screen.getByRole("button", { name: text.submitting })).toBeDisabled();
    // Also runs the effect that moves the focus, which follows the render.
    await act(async () => post.resolve(UNSUBSCRIBED));
    expect(await title(text.done)).toHaveFocus();
    expect(unsubscribeEmail).toHaveBeenCalledExactlyOnceWith(TOKEN);
    expect(screen.queryByRole("button", { name: text.submit })).toBeNull();
  });

  it("confirms directly when already unsubscribed", async () => {
    vi.mocked(getUnsubscribe).mockResolvedValue(UNSUBSCRIBED);
    open();
    expect(await title(text.done)).toBeVisible();
    expect(screen.queryByRole("button", { name: text.submit })).toBeNull();
    expect(unsubscribeEmail).not.toHaveBeenCalled();
  });

  it("stays neutral about an unknown token", async () => {
    vi.mocked(getUnsubscribe).mockRejectedValue(NOT_FOUND);
    open();
    expect(await screen.findByText(text.notFound)).toBeVisible();
    expect(screen.queryByRole("button", { name: text.retry })).toBeNull();
  });

  it("stays neutral when the token is refused on confirmation", async () => {
    vi.mocked(unsubscribeEmail).mockRejectedValue(NOT_FOUND);
    open();
    await click(text.submit);
    expect(await screen.findByText(text.notFound)).toBeVisible();
    // Not in the header either.
    expect(screen.queryByText(/Clinique Test/)).toBeNull();
  });

  it("can load again after a network error", async () => {
    const retry = Promise.withResolvers<typeof SUBSCRIBED>();
    vi.mocked(getUnsubscribe)
      .mockRejectedValueOnce(OFFLINE)
      .mockReturnValueOnce(retry.promise);
    open();
    expect(await screen.findByText(text.loadError)).toBeVisible();
    await click(text.retry);
    // Also runs the effect that moves the focus, which follows the render.
    await act(async () => retry.resolve(SUBSCRIBED));
    expect(await title(text.title)).toHaveFocus();
    expect(unsubscribeEmail).not.toHaveBeenCalled();
  });

  it("can confirm again after an unclear outcome", async () => {
    vi.mocked(unsubscribeEmail).mockRejectedValueOnce(OFFLINE);
    open();
    await click(text.submit);
    expect(await screen.findByRole("alert")).toHaveTextContent(
      text.submitError,
    );
    await click(text.retry);
    expect(await title(text.done)).toBeVisible();
    expect(unsubscribeEmail).toHaveBeenCalledTimes(2);
  });
});
