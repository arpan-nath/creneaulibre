import { act, renderHook } from "@testing-library/react";
import { beforeEach, expect, it, vi } from "vitest";
import type { MeResponse } from "@/types/api";
import { getMe } from "./api";

vi.mock("./api", async (importOriginal) => ({
  ...(await importOriginal<typeof import("./api")>()),
  getMe: vi.fn(),
}));

const ME: MeResponse = {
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
};
const SAVED = { clinicId: 1, address: "12, rue Masson", phone: "514" };

/** The store lives in the module: a new one for each test. */
async function openSession() {
  vi.resetModules();
  const session = await import("./session");
  vi.mocked((await import("./api")).getMe).mockResolvedValue(ME);
  const { result } = renderHook(() => session.useSession());
  await act(() => session.signIn());
  return { ...session, state: () => result.current };
}

beforeEach(() => vi.mocked(getMe).mockReset());

it("applies saved contact details at once", async () => {
  const { updateSessionContact, state } = await openSession();
  act(() => updateSessionContact(SAVED));
  expect(state()).toMatchObject({
    status: "authenticated",
    session: { ...ME, address: "12, rue Masson", phone: "514" },
  });
});

it("ignores the contact details of another clinic", async () => {
  const { updateSessionContact, state } = await openSession();
  act(() => updateSessionContact({ ...SAVED, clinicId: 2 }));
  expect(state()).toMatchObject({ session: ME });
});

it("does not let an older read undo them", async () => {
  const { updateSessionContact, refreshSession, state } = await openSession();
  const api = await import("./api");
  let answer: (me: MeResponse) => void = () => {};
  vi.mocked(api.getMe).mockReturnValueOnce(
    new Promise((resolve) => {
      answer = resolve;
    }),
  );
  const refreshed = refreshSession();
  vi.mocked(api.getMe).mockResolvedValue({ ...ME, ...SAVED });
  await act(async () => {
    updateSessionContact(SAVED);
    answer(ME);
    await refreshed;
  });
  expect(state()).toMatchObject({ session: { address: "12, rue Masson" } });
});
