import { useSyncExternalStore } from "react";
import type { ClinicContactResponse, MeResponse } from "@/types/api";
import { ApiError, getMe, isServiceBusy, logout } from "./api";

export type Session = MeResponse;

export interface AuthenticatedState {
  status: "authenticated";
  session: Session;
  /** Identifies one sign-in, so a late 401 cannot end a newer session. */
  epoch: number;
}

export type SessionState =
  | { status: "loading" }
  | AuthenticatedState
  | { status: "anonymous" }
  /**
   * The API could not tell (network, 5xx): retry with refreshSession().
   * busy: it answered that it is overloaded, so the connection is fine.
   */
  | { status: "error"; busy?: boolean };

const LOADING: SessionState = { status: "loading" };

/** Written by versions that kept the JWT in localStorage. Only ever removed. */
const LEGACY_KEYS = ["token", "clinicId", "email", "clinicSlug", "clinicName"];

const listeners = new Set<() => void>();
/** In memory only: the credential itself is an HttpOnly cookie. */
let state: SessionState = LOADING;
let epoch = 0;
/** The only getMe() allowed to change the state; aborted once superseded. */
let inFlight: { controller: AbortController; promise: Promise<void> } | null =
  null;
/** Tells the other tabs, which share the cookie, that it has changed. */
let channel: BroadcastChannel | null = null;

function setState(next: SessionState) {
  state = next;
  listeners.forEach((listener) => listener());
}

function cancelInFlight() {
  inFlight?.controller.abort();
  inFlight = null;
}

async function fetchSession(controller: AbortController): Promise<void> {
  const { signal } = controller;
  try {
    const session = await getMe(signal);
    if (!signal.aborted) setState({ status: "authenticated", session, epoch });
  } catch (error) {
    // Superseded by a newer sign-in, sign-out or read: ignore the outcome.
    if (signal.aborted) return;
    if (error instanceof ApiError && error.status === 401) {
      setState({ status: "anonymous" });
    } else if (state.status !== "authenticated") {
      // A failed background refresh keeps the known session.
      setState({ status: "error", busy: isServiceBusy(error) });
    }
    throw error;
  } finally {
    if (inFlight?.controller === controller) inFlight = null;
  }
}

/** Reads the session again, ignoring any read already in progress. */
function startFetch(): Promise<void> {
  cancelInFlight();
  const controller = new AbortController();
  const promise = fetchSession(controller);
  inFlight = { controller, promise };
  return promise;
}

/** Never rejects: the outcome is in the state. Concurrent calls share a read. */
export async function refreshSession(): Promise<void> {
  if (state.status === "error") setState(LOADING);
  try {
    await (inFlight?.promise ?? startFetch());
  } catch {
    // Already reflected in the state.
  }
}

/**
 * Opens the session after a successful login or registration, whose response
 * has set the cookie. Rejects if the session cannot be read.
 */
export async function signIn(): Promise<void> {
  epoch += 1;
  channel?.postMessage(null);
  await startFetch();
}

/** Always ends the in-memory session, even if the API cannot be reached. */
export async function signOut(): Promise<void> {
  const startedAt = epoch;
  try {
    await logout();
  } catch {
    // The cookie may remain until it expires, but this page forgets it.
  }
  channel?.postMessage(null);
  // Another account may have signed in while waiting.
  if (epoch !== startedAt) return;
  cancelInFlight();
  setState({ status: "anonymous" });
}

/** To call on a 401, with the epoch the refused request was sent under. */
export function expireSession(requestEpoch: number): void {
  if (state.status !== "authenticated" || state.epoch !== requestEpoch) return;
  cancelInFlight();
  setState({ status: "anonymous" });
}

/** Applies saved contact details, without waiting for another read. */
export function updateSessionContact({
  clinicId,
  address,
  phone,
}: ClinicContactResponse): void {
  if (state.status !== "authenticated") return;
  // Another account may have signed in while saving.
  if (state.session.clinicId !== clinicId) return;
  setState({ ...state, session: { ...state.session, address, phone } });
  // A read in progress may predate the change: start it again.
  if (inFlight) startFetch().catch(() => {});
}

function removeLegacyStorage() {
  try {
    for (const key of LEGACY_KEYS) localStorage.removeItem(`creneaulibre.${key}`);
  } catch {
    // Storage is blocked: nothing was written there.
  }
}

/** Starts the store for this page. Returns the matching cleanup. */
export function startSession(): () => void {
  removeLegacyStorage();
  if (typeof BroadcastChannel === "function") {
    channel = new BroadcastChannel("creneaulibre.session");
    channel.onmessage = () => {
      epoch += 1;
      // On failure the state already reflects it.
      startFetch().catch(() => {});
    };
  }
  if (state.status === "loading") void refreshSession();
  return () => {
    channel?.close();
    channel = null;
  };
}

function subscribe(listener: () => void) {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
}

const getSnapshot = () => state;
const getServerSnapshot = () => LOADING;

export function useSession(): SessionState {
  return useSyncExternalStore(subscribe, getSnapshot, getServerSnapshot);
}
