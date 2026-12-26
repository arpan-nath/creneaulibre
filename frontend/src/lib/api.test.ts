import { afterEach, expect, it, vi } from "vitest";
import { getAuditLogs } from "./api";

afterEach(() => vi.unstubAllGlobals());

it("reads the audit log under /api/v1, without doubling /api", async () => {
  const fetchMock = vi.fn(async () => new Response('{"items":[]}'));
  vi.stubGlobal("fetch", fetchMock);
  await getAuditLogs({ action: "SLOT_CREATED", entityType: "" });
  expect(fetchMock).toHaveBeenCalledWith(
    expect.stringMatching(
      /^https?:\/\/[^/]+\/api\/v1\/audit-logs\?action=SLOT_CREATED&page=0&size=25$/,
    ),
    expect.objectContaining({ method: "GET", credentials: "include" }),
  );
});
