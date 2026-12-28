import { StrictMode } from "react";
import { act, render, screen } from "@testing-library/react";
import { beforeEach, expect, it, vi } from "vitest";
import { ApiError, listWaitlist } from "@/lib/api";
import { expireSession } from "@/lib/session";
import { visit } from "@/test/navigation";
import type { WaitlistEntryDto, WaitlistStatus } from "@/types/api";
import {
  useShareWaitlistCount,
  useWaitlistCount,
  WaitlistCountLoader,
  WaitlistCountProvider,
} from "./WaitlistCount";

vi.mock("next/navigation", () => import("@/test/navigation"));
vi.mock("@/lib/session", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/session")>()),
  expireSession: vi.fn(),
}));
vi.mock("@/lib/api", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/api")>()),
  listWaitlist: vi.fn(),
}));

interface Read {
  clinicId: number;
  signal: AbortSignal;
  resolve: (entries: WaitlistEntryDto[]) => void;
  reject: (error: unknown) => void;
}
/** Every call to listWaitlist, answered by hand. */
let reads: Read[];

beforeEach(() => {
  vi.clearAllMocks();
  reads = [];
  vi.mocked(listWaitlist).mockImplementation(
    (clinicId, signal) =>
      new Promise((resolve, reject) => {
        reads.push({ clinicId, signal: signal!, resolve, reject });
      }),
  );
});

const entries = (...statuses: WaitlistStatus[]) =>
  statuses.map(
    (status, id): WaitlistEntryDto => ({
      id,
      clinicId: 1,
      serviceId: 1,
      patientName: `Patient ${id}`,
      patientEmail: "patient@example.com",
      patientPhone: null,
      notifyChannel: "EMAIL",
      status,
      createdAt: "2026-12-20T15:00:00Z",
    }),
  );

interface AppProps {
  clinicId?: number;
  /** Count given by the dashboard page, once it has read the list. */
  shared?: number | null;
}

function Page({ clinicId = 1, shared = null }: AppProps) {
  useShareWaitlistCount(clinicId, shared);
  return <output>{String(useWaitlistCount(clinicId))}</output>;
}

function App({ clinicId = 1, shared }: AppProps) {
  return (
    <WaitlistCountProvider>
      <Page clinicId={clinicId} shared={shared} />
      <WaitlistCountLoader clinicId={clinicId} />
    </WaitlistCountProvider>
  );
}

const shown = () => screen.getByRole("status").textContent;
const settle = (settleRead: () => void) => act(async () => settleRead());

it.each(["calendar", "team", "billing", "audit"])(
  "reads the count when landing on /dashboard/%s",
  async (page) => {
    visit(`/dashboard/${page}`);
    render(<App />);
    expect(shown()).toBe("null");
    await settle(() =>
      reads[0].resolve(entries("WAITING", "NOTIFIED", "CLAIMED", "CANCELLED")),
    );
    expect(shown()).toBe("2");
    expect(reads.map(({ clinicId }) => clinicId)).toEqual([1]);
  },
);

it("leaves /dashboard read the list, and never reads a known count", () => {
  visit("/dashboard");
  const { rerender } = render(<App />);
  rerender(<App shared={4} />);
  visit("/dashboard/team");
  expect(shown()).toBe("4");
  expect(reads).toHaveLength(0);
});

it("does not read again when moving between sub-pages", async () => {
  visit("/dashboard/team");
  render(<App />);
  visit("/dashboard/billing");
  expect(reads).toHaveLength(1);
  expect(reads[0].signal.aborted).toBe(false);
  await settle(() => reads[0].resolve([]));
  // Zero is a known count too.
  expect(shown()).toBe("0");
  visit("/dashboard/audit");
  expect(reads).toHaveLength(1);
});

it("gives way to /dashboard, whose count wins", async () => {
  visit("/dashboard/team");
  const { rerender } = render(<App />);
  visit("/dashboard");
  expect(reads[0].signal.aborted).toBe(true);
  rerender(<App shared={5} />);
  await settle(() => reads[0].resolve(entries("WAITING")));
  expect(shown()).toBe("5");
  expect(reads).toHaveLength(1);
});

it("reads the count if /dashboard was left before knowing it", () => {
  visit("/dashboard");
  render(<App />);
  expect(reads).toHaveLength(0);
  visit("/dashboard/team");
  expect(reads).toHaveLength(1);
});

it("ignores a late answer for the previous clinic", async () => {
  visit("/dashboard/team");
  const { rerender } = render(<App clinicId={1} />);
  rerender(<App clinicId={2} />);
  expect(reads.map(({ clinicId }) => clinicId)).toEqual([1, 2]);
  expect(reads[0].signal.aborted).toBe(true);
  await settle(() => reads[1].resolve(entries("WAITING")));
  await settle(() => reads[0].resolve(entries("WAITING", "WAITING")));
  expect(shown()).toBe("1");
});

it("aborts the read when unmounted", () => {
  visit("/dashboard/team");
  render(<App />).unmount();
  expect(reads[0].signal.aborted).toBe(true);
});

it("keeps a single live read in Strict Mode", () => {
  visit("/dashboard/team");
  render(<App />, { wrapper: StrictMode });
  expect(reads.filter(({ signal }) => !signal.aborted)).toHaveLength(1);
});

it.each([401, 500])("stays silent on a failure (%i)", async (status) => {
  visit("/dashboard/team");
  render(<App />);
  await settle(() => reads[0].reject(new ApiError(status, null, "Failed")));
  expect(shown()).toBe("null");
  expect(expireSession).not.toHaveBeenCalled();
  expect(reads).toHaveLength(1);
});
