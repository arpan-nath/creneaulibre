import { afterEach, expect, it, vi } from "vitest";
import {
  attestWaitlistConsent,
  getAdminStats,
  getAuditLogs,
  getCancelPreview,
  getMe,
  getUnsubscribe,
  unsubscribeEmail,
  updateClinicContact,
} from "./api";

afterEach(() => vi.unstubAllGlobals());

function stubFetch(body: unknown) {
  const fetchMock = vi.fn(async () => new Response(JSON.stringify(body)));
  vi.stubGlobal("fetch", fetchMock);
  return fetchMock;
}

it("reads the audit log under /api/v1, without doubling /api", async () => {
  const fetchMock = stubFetch({ items: [] });
  await getAuditLogs({ action: "SLOT_CREATED", entityType: "" });
  expect(fetchMock).toHaveBeenCalledWith(
    expect.stringMatching(
      /^https?:\/\/[^/]+\/api\/v1\/audit-logs\?action=SLOT_CREATED&page=0&size=25$/,
    ),
    expect.objectContaining({ method: "GET", credentials: "include" }),
  );
});

it("reads the preview of a cancellation", async () => {
  const preview = { slotId: 42, totalEligible: 0, recipients: [] };
  const fetchMock = stubFetch(preview);
  await expect(getCancelPreview(1, 42)).resolves.toEqual(preview);
  expect(fetchMock).toHaveBeenCalledWith(
    expect.stringMatching(/\/api\/clinics\/1\/slots\/42\/cancel-preview$/),
    expect.objectContaining({ method: "GET", credentials: "include" }),
  );
});

it("updates the contact details with PATCH", async () => {
  const fetchMock = stubFetch({ clinicId: 1, address: null, phone: "514" });
  await updateClinicContact(1, { address: null, phone: "514" });
  expect(fetchMock).toHaveBeenCalledWith(
    expect.stringMatching(/\/api\/clinics\/1\/contact$/),
    expect.objectContaining({
      method: "PATCH",
      body: '{"address":null,"phone":"514"}',
    }),
  );
});

it("fills the contact details missing from an older API", async () => {
  stubFetch({ clinicId: 1, role: "STAFF" });
  await expect(getMe()).resolves.toMatchObject({
    role: "STAFF",
    address: null,
    phone: null,
  });
});

it("reads the admin statistics with the session cookie alone", async () => {
  const fetchMock = stubFetch({});
  await getAdminStats();
  expect(fetchMock).toHaveBeenCalledWith(
    expect.stringMatching(/^https?:\/\/[^/]+\/api\/admin\/stats$/),
    expect.objectContaining({ method: "GET", credentials: "include" }),
  );
  // A credential for servers only. Headers ignores the case of the names.
  const [, init] = fetchMock.mock.calls[0] as unknown as [string, RequestInit];
  const headers = new Headers(init.headers);
  expect(headers.get("Accept")).toBe("application/json");
  expect(headers.has("X-Admin-Token")).toBe(false);
});

it("attests the consent of a waitlist entry for one channel", async () => {
  const fetchMock = stubFetch({ id: 7 });
  await attestWaitlistConsent(1, 7, "SMS");
  expect(fetchMock).toHaveBeenCalledWith(
    expect.stringMatching(/\/api\/clinics\/1\/waitlist\/7\/consent$/),
    expect.objectContaining({
      method: "POST",
      body: '{"channel":"SMS","consentAttested":true}',
    }),
  );
});

it.each([
  ["GET", getUnsubscribe],
  ["POST", unsubscribeEmail],
] as const)("encodes the token to unsubscribe (%s)", async (method, call) => {
  const answer = { clinicName: "Clinique", emailUnsubscribed: true };
  const fetchMock = stubFetch(answer);
  await expect(call("a/b")).resolves.toEqual(answer);
  expect(fetchMock).toHaveBeenCalledWith(
    expect.stringMatching(/\/api\/public\/unsubscribe\/a%2Fb$/),
    expect.objectContaining({ method, body: undefined }),
  );
});
