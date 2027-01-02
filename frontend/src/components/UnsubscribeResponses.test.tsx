import { cleanup, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import PatientLayout from "@/app/(patient)/layout";
import { getUnsubscribe, unsubscribeEmail } from "@/lib/api";
import { renderInLanguage } from "@/test/renderInLanguage";
import { BUSY_TEXTS, SERVICE_BUSY_BODY } from "@/test/serviceBusy";
import { Unsubscribe } from "./Unsubscribe";

vi.mock("next/navigation", () => import("@/test/navigation"));
vi.mock("next/link", () => import("@/test/navigation"));

type Answer = { status: number; body?: unknown; raw?: string };

const SUBSCRIBED = { clinicName: "Clinique Test", emailUnsubscribed: false };
const UNSUBSCRIBED = { clinicName: "Clinique Test", emailUnsubscribed: true };
const RECORDED = {
  code: "UNSUBSCRIBE_RECORDED_PENDING",
  message: "Server message that must not be displayed.",
};

const TEXTS = {
  fr: {
    recorded:
      "Votre demande est enregistrée. Vous ne recevrez plus de courriels de cet établissement.",
    title: "Se désinscrire des courriels de Clinique Test ?",
    submit: "Confirmer la désinscription",
    done: "Vous êtes désinscrit des courriels de Clinique Test.",
    loadError:
      "Impossible d'afficher cette page. Vérifiez votre connexion et réessayez.",
    submitError:
      "Nous n'avons pas pu confirmer votre désinscription. Vérifiez votre connexion et réessayez.",
    retry: "Réessayer",
  },
  en: {
    recorded:
      "Your request has been recorded. You will no longer receive emails from this business.",
    title: "Unsubscribe from emails from Clinique Test?",
    submit: "Confirm unsubscription",
    done: "You are unsubscribed from emails from Clinique Test.",
    loadError:
      "We could not display this page. Check your connection and try again.",
    submitError:
      "We could not confirm that you are unsubscribed. Check your connection and try again.",
    retry: "Try again",
  },
} as const;

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});

let requests: string[] = [];

function serve(get: Answer, post: Answer = { status: 500 }) {
  requests = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (url: string, init: RequestInit) => {
      const method = init.method ?? "GET";
      if (!url.endsWith("/public/unsubscribe/token")) {
        return new Promise<Response>(() => {});
      }
      requests.push(method);
      const answer = method === "POST" ? post : get;
      const body =
        answer.status === 204 || answer.status === 205
          ? null
          : (answer.raw ?? JSON.stringify(answer.body));
      return new Response(body, {
        status: answer.status,
        headers: answer.status === 503 ? { "Retry-After": "2" } : {},
      });
    }),
  );
}

const INVALID_DONE: [string, Answer][] = [
  ["201", { status: 201, body: UNSUBSCRIBED }],
  ["203", { status: 203, body: UNSUBSCRIBED }],
  ["204", { status: 204 }],
  ["202 with a done body", { status: 202, body: UNSUBSCRIBED }],
  [
    "202 with an unknown code",
    { status: 202, body: { code: "OTHER", message: "Unknown" } },
  ],
  [
    "202 with a non-string message",
    { status: 202, body: { ...RECORDED, message: 1 } },
  ],
  [
    "202 with contradictory fields",
    { status: 202, body: { ...RECORDED, ...UNSUBSCRIBED } },
  ],
  ["200 with the recorded body", { status: 200, body: RECORDED }],
  ["200 with null", { status: 200, body: null }],
  ["200 with an array", { status: 200, body: [UNSUBSCRIBED] }],
  ["200 with an empty object", { status: 200, body: {} }],
  ["200 with invalid JSON", { status: 200, raw: "<html>" }],
  [
    "200 with a string flag",
    { status: 200, body: { ...UNSUBSCRIBED, emailUnsubscribed: "true" } },
  ],
  [
    "200 with a numeric flag",
    { status: 200, body: { ...UNSUBSCRIBED, emailUnsubscribed: 1 } },
  ],
  [
    "200 without a clinic name",
    { status: 200, body: { emailUnsubscribed: true } },
  ],
  [
    "200 with a non-string clinic name",
    { status: 200, body: { ...UNSUBSCRIBED, clinicName: null } },
  ],
  ["200 with false on confirmation", { status: 200, body: SUBSCRIBED }],
];

describe.each(["fr", "en"] as const)(
  "unsubscribe HTTP responses (%s)",
  (lang) => {
    const text = TEXTS[lang];

    async function open(method: "GET" | "POST", answer: Answer) {
      if (method === "GET") serve(answer);
      else serve({ status: 200, body: SUBSCRIBED }, answer);
      renderInLanguage(lang, <Unsubscribe token="token" />, PatientLayout);
      if (method === "POST") {
        await userEvent.click(
          await screen.findByRole("button", { name: text.submit }),
        );
      }
    }

    async function expectError(method: "GET" | "POST", message?: string) {
      const expected =
        message ?? (method === "GET" ? text.loadError : text.submitError);
      if (method === "POST") {
        expect(await screen.findByRole("alert")).toHaveTextContent(expected);
      } else {
        expect(await screen.findByText(expected)).toBeVisible();
      }
      expect(
        screen.getByRole("button", { name: text.retry }),
      ).toBeEnabled();
      expect(screen.queryByText(text.done)).toBeNull();
      expect(screen.queryByText(text.recorded)).toBeNull();
      expect(requests).toEqual(method === "GET" ? ["GET"] : ["GET", "POST"]);
    }

    it.each(["GET", "POST"] as const)(
      "%s 202 shows only the approved recorded message",
      async (method) => {
        await open(method, { status: 202, body: RECORDED });
        // The POST keeps the name returned by the earlier GET.
        const recorded =
          method === "GET"
            ? text.recorded
            : lang === "fr"
              ? "Votre demande est enregistrée. Vous ne recevrez plus de courriels de Clinique Test."
              : "Your request has been recorded. You will no longer receive emails from Clinique Test.";
        // Wait for the precise recorded state, then check every character.
        const heading = await screen.findByRole("heading", {
          level: 1,
          name: recorded,
        });
        expect(heading.textContent).toBe(recorded);
        const live = heading.closest('[role="status"]');
        expect(live).toHaveAttribute("aria-live", "polite");
        await waitFor(() => expect(heading).toHaveFocus());
        const main = screen.getByRole("main");
        expect(main.textContent).toBe(recorded);
        expect(main.textContent).not.toMatch(/désinscrit|unsubscribed/i);
        expect(main.querySelector("form, button, input")).toBeNull();
        expect(requests).toEqual(
          method === "GET" ? ["GET"] : ["GET", "POST"],
        );
      },
    );

    it.each(["GET", "POST"] as const)(
      "%s 200 with true shows the existing done state",
      async (method) => {
        await open(method, { status: 200, body: UNSUBSCRIBED });
        expect(
          await screen.findByRole("heading", { level: 1, name: text.done }),
        ).toBeVisible();
        expect(screen.queryByText(text.recorded)).toBeNull();
      },
    );

    it("GET 200 with false shows the form without changing anything", async () => {
      await open("GET", { status: 200, body: SUBSCRIBED });
      expect(
        await screen.findByRole("heading", { level: 1, name: text.title }),
      ).toBeVisible();
      expect(
        screen.getByRole("button", { name: text.submit }),
      ).toBeEnabled();
      expect(screen.queryByText(text.done)).toBeNull();
      expect(screen.queryByText(text.recorded)).toBeNull();
      expect(requests).toEqual(["GET"]);
    });

    it.each(INVALID_DONE)(
      "POST %s is an error, never done",
      async (_name, answer) => {
        await open("POST", answer);
        await expectError("POST");
      },
    );

    it.each(
      INVALID_DONE.filter(
        ([, answer]) => answer.body !== SUBSCRIBED,
      ),
    )("GET %s is an error", async (_name, answer) => {
      await open("GET", answer);
      await expectError("GET");
    });

    it.each([
      ["GET", 503],
      ["POST", 503],
      ["GET", 500],
      ["POST", 500],
    ] as const)(
      "%s %i keeps its existing error handling",
      async (method, status) => {
        await open(method, {
          status,
          body:
            status === 503
              ? SERVICE_BUSY_BODY
              : { code: "INTERNAL_ERROR", message: "Oops" },
        });
        await expectError(
          method,
          status === 503 ? BUSY_TEXTS[lang] : undefined,
        );
      },
    );
  },
);

describe("unsubscribe error response details", () => {
  it.each([
    ["GET", getUnsubscribe],
    ["POST", unsubscribeEmail],
  ] as const)("%s preserves status, code and Retry-After", async (method, call) => {
    const busy = { status: 503, body: SERVICE_BUSY_BODY };
    serve(busy, busy);
    await expect(call("token")).rejects.toMatchObject({
      status: 503,
      code: "SERVICE_BUSY",
      retryAfterSeconds: 2,
    });
    const failure = {
      status: 500,
      body: { code: "INTERNAL_ERROR", message: "Oops" },
    };
    serve(failure, failure);
    await expect(call("token")).rejects.toMatchObject({
      status: 500,
      code: "INTERNAL_ERROR",
    });
    expect(requests).toEqual([method]);
  });
});
