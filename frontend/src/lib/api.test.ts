import { afterEach, describe, expect, it, vi } from "vitest";
import { SERVICE_BUSY_BODY } from "@/test/serviceBusy";
import type { WaitlistEntryDto } from "@/types/api";
import {
  ApiError,
  attestWaitlistConsent,
  busyDelayMs,
  channelConsent,
  DEFAULT_BUSY_DELAY_MS,
  getAdminStats,
  getAuditLogs,
  getCancelPreview,
  getMe,
  getSlotDeliveries,
  getUnsubscribe,
  isServiceBusy,
  rejectedContact,
  unsubscribeEmail,
  updateClinicContact,
} from "./api";

afterEach(() => vi.unstubAllGlobals());

function stubFetch(body: unknown) {
  const fetchMock = vi.fn(async () => new Response(JSON.stringify(body)));
  vi.stubGlobal("fetch", fetchMock);
  return fetchMock;
}

describe("errors", () => {
  async function failure(
    status: number,
    body: string,
    headers: Record<string, string> = {},
  ): Promise<ApiError> {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => new Response(body, { status, headers })),
    );
    const error: unknown = await getMe().catch((cause: unknown) => cause);
    expect(error).toBeInstanceOf(ApiError);
    return error as ApiError;
  }
  const BUSY = JSON.stringify(SERVICE_BUSY_BODY);

  it("recognizes an overloaded API", async () => {
    const error = await failure(503, BUSY, { "Retry-After": "2" });
    expect(isServiceBusy(error)).toBe(true);
    expect(error).toMatchObject({ ...SERVICE_BUSY_BODY, retryAfterSeconds: 2 });
  });

  it("goes by the code, not by the status", () => {
    for (const error of [
      new ApiError(503, "BILLING_NOT_CONFIGURED", "No"),
      new ApiError(503, null, "Down"),
      new ApiError(500, "INTERNAL_ERROR", "Oops"),
      new ApiError(429, "TOO_MANY_REQUESTS", "Slow down"),
      new ApiError(0, "TIMEOUT", "Timeout"),
      new Error("SERVICE_BUSY"),
      { status: 503, code: "SERVICE_BUSY" },
      null,
    ]) {
      expect(isServiceBusy(error)).toBe(false);
    }
  });

  it.each([
    ["2", 2],
    ["0", 0],
    [" 12 ", 12],
    ["30", 30],
    ["31", 30],
    [" 120 ", 30],
    ["99999999999999999999", 30],
    ["", null],
    ["-1", null],
    ["1.5", null],
    ["1e3", null],
    ["soon", null],
    ["Fri, 01 Jan 2027 00:00:00 GMT", null],
  ])("reads Retry-After: %j as %j", async (header, expected) => {
    const error = await failure(503, BUSY, { "Retry-After": header });
    expect(error.retryAfterSeconds).toBe(expected);
  });

  it("reads Retry-After whatever the body", async () => {
    const error = await failure(429, "<html>", { "Retry-After": "30" });
    expect(error).toMatchObject({ status: 429, code: null });
    expect(error.retryAfterSeconds).toBe(30);
  });

  it("gives the delay before reading again from a busy API", async () => {
    const delay = async (headers?: Record<string, string>) =>
      busyDelayMs(await failure(503, BUSY, headers));
    expect(await delay({ "Retry-After": "2" })).toBe(2_000);
    expect(await delay({ "Retry-After": "0" })).toBe(0);
    expect(await delay({ "Retry-After": "600" })).toBe(30_000);
    expect(await delay({ "Retry-After": "soon" })).toBe(DEFAULT_BUSY_DELAY_MS);
    expect(await delay()).toBe(DEFAULT_BUSY_DELAY_MS);
    const limited = async (headers?: Record<string, string>) =>
      busyDelayMs(await failure(429, "", headers));
    expect(await limited({ "Retry-After": "7" })).toBe(7_000);
    expect(await limited()).toBe(30_000);
  });

  it("has no delay without the header, nor by default", async () => {
    expect((await failure(503, BUSY)).retryAfterSeconds).toBeNull();
    expect(new ApiError(0, null, "Down").retryAfterSeconds).toBeNull();
    const cause = new Error("cause");
    const error = new ApiError(0, null, "Down", { cause });
    expect(error.cause).toBe(cause);
    expect(error.retryAfterSeconds).toBeNull();
  });
});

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

it("reads the deliveries of a slot, without doubling /api nor caching", async () => {
  const deliveries = {
    summary: { pending: 0, sent: 0, delivered: 0, failed: 0 },
    items: [],
  };
  const fetchMock = stubFetch(deliveries);
  await expect(getSlotDeliveries(42)).resolves.toEqual(deliveries);
  expect(fetchMock).toHaveBeenCalledExactlyOnceWith(
    expect.stringMatching(/^https?:\/\/[^/]+\/api\/slots\/42\/deliveries$/),
    expect.objectContaining({
      method: "GET",
      credentials: "include",
      cache: "no-store",
    }),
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
  stubFetch({ clinicId: 1, role: "STAFF", adminAccount: false });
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
    expect.stringMatching(/^https?:\/\/[^/]+\/api\/admin\/stats\?window=7d$/),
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

  it.each(["OK", "NO_CONSENT", "OPTED_OUT", "UNAVAILABLE", "NOT_PROVIDED"])(
    "keeps a known status: %s",
    (smsStatus) => expect(consent({ smsStatus })).toBe(smsStatus),
  );

  it("keeps an unavailable email", () => {
    const entry = { patientEmail: "marie@example.com" } as WaitlistEntryDto;
    expect(
      channelConsent({ ...entry, emailStatus: "UNAVAILABLE" }, "EMAIL"),
    ).toBe("UNAVAILABLE");
  });

  it.each([undefined, null, "PAUSED"])(
    "never takes %s for a consent",
    (smsStatus) => {
      expect(consent({ smsStatus, notifyChannel: "SMS" })).toBeNull();
      expect(consent({ smsStatus, patientPhone: null })).toBe("NOT_PROVIDED");
    },
  );
});

describe("rejectedContact", () => {
  const PHONE = "Le téléphone du patient est invalide.";
  const EMAIL = "Le courriel du patient est invalide.";
  const patientPhone = "+15145550199";
  const patientEmail = "marie@example.com";
  const both = { patientPhone, patientEmail };

  it.each([
    [PHONE, both, "SMS"],
    [EMAIL, both, "EMAIL"],
    [PHONE, { patientPhone }, "SMS"],
    [EMAIL, { patientEmail }, "EMAIL"],
    // Unknown message: the contact that was sent, the phone first.
    ["Request failed with status 400", { patientPhone }, "SMS"],
    ["Request failed with status 400", { patientEmail }, "EMAIL"],
    ["Request failed with status 400", both, "SMS"],
    // A contact that was not sent has no field to show the error on.
    [PHONE, { patientEmail }, "EMAIL"],
    [EMAIL, { patientPhone }, "SMS"],
    [PHONE, {}, null],
  ])("reads %j for %j", (message, sent, expected) => {
    const error = new ApiError(400, "INVALID_CONTACT", message);
    expect(rejectedContact(error, sent)).toBe(expected);
  });

  it("ignores any other error, whatever its message", () => {
    for (const error of [
      new ApiError(400, "VALIDATION_ERROR", PHONE),
      new ApiError(400, "VALIDATION_ERROR", `Requête invalide : ${EMAIL}`),
      new ApiError(400, "CONSENT_REQUIRED", PHONE),
      new ApiError(500, "INTERNAL_ERROR", PHONE),
      new ApiError(400, null, PHONE),
      new Error(PHONE),
    ]) {
      expect(rejectedContact(error, both)).toBeNull();
    }
  });
});
