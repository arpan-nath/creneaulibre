import { cleanup, fireEvent, screen } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, expect, it, vi } from "vitest";
import { SiteHeader } from "@/components/Header";
import { renderInLanguage } from "@/test/renderInLanguage";
import PageError from "./error";

vi.mock("next/navigation", () => import("@/test/navigation"));
vi.mock("next/link", () => import("@/test/navigation"));

/** Only for its language switcher: the error page brings its main element. */
function HeaderOnly({ children }: { children: ReactNode }) {
  return (
    <>
      <SiteHeader />
      {children}
    </>
  );
}

const TEXTS = {
  fr: {
    title: "Une erreur est survenue",
    text: /^Cette page n'a pas pu s'afficher\./,
    retry: "Réessayer",
  },
  en: {
    title: "Something went wrong",
    text: /^This page could not be displayed\./,
    retry: "Try again",
  },
} as const;

afterEach(cleanup);

it.each(["fr", "en"] as const)(
  "explains a crash without its message, and tries again (%s)",
  (lang) => {
    const text = TEXTS[lang];
    const retry = vi.fn();
    renderInLanguage(
      lang,
      <PageError error={new Error("Patiente Secrète 514 555-0199")} retry={retry} />,
      HeaderOnly,
    );
    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent(text.title);
    expect(screen.getByRole("alert")).toHaveTextContent(text.title);
    expect(screen.getByText(text.text)).toBeVisible();
    expect(screen.getByRole("main")).toContainElement(screen.getByRole("alert"));
    expect(document.documentElement.outerHTML).not.toContain("Secrète");

    expect(retry).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole("button", { name: text.retry }));
    expect(retry).toHaveBeenCalledOnce();
  },
);
