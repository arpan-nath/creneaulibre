import { afterEach, describe, expect, it, vi } from "vitest";
import type { WaitlistEntryDto } from "@/types/api";
import {
  ApiError,
  attestWaitlistConsent,
  channelConsent,
  getAdminStats,
  getAuditLogs,
  getCancelPreview,
  getMe,
  getUnsubscribe,
  isPhoneRejected,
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

describe("channelConsent", () => {
  const consent = (entry: object) => {
    const full = { patientPhone: "+15145550199", patientEmail: null, ...entry };
    return channelConsent(full as WaitlistEntryDto, "SMS");
  };

  it.each(["OK", "NO_CONSENT", "OPTED_OUT", "NOT_PROVIDED"])(
    "keeps a known status: %s",
    (smsStatus) => expect(consent({ smsStatus })).toBe(smsStatus),
  );

  it.each([undefined, null, "PAUSED"])(
    "never takes %s for a consent",
    (smsStatus) => {
      expect(consent({ smsStatus, notifyChannel: "SMS" })).toBeNull();
      expect(consent({ smsStatus, patientPhone: null })).toBe("NOT_PROVIDED");
    },
  );
});

describe("isPhoneRejected", () => {
  const PHONE = "+15145550199";
  const invalid = (message: string) =>
    new ApiError(400, "VALIDATION_ERROR", message);

  it.each([
    ["Requête invalide : le téléphone du patient est invalide.", true],
    [
      "Requête invalide : le courriel du patient est invalide ; le téléphone du patient est invalide.",
      true,
    ],
    // Nothing recognizable: the phone is the likely reason.
    ["Request failed with status 400", true],
    ["Requête invalide : le courriel du patient est invalide.", false],
    ["Requête invalide : le service est obligatoire.", false],
  ])("reads the message: %s", (message, expected) => {
    expect(isPhoneRejected(invalid(message), PHONE)).toBe(expected);
  });

  it("needs a phone number and a validation error", () => {
    const message = "le téléphone du patient est invalide";
    expect(isPhoneRejected(invalid(message), undefined)).toBe(false);
    for (const error of [
      new ApiError(400, "CONSENT_REQUIRED", message),
      new ApiError(500, "INTERNAL_ERROR", message),
      new Error(message),
    ]) {
      expect(isPhoneRejected(error, PHONE)).toBe(false);
    }
  });
});
