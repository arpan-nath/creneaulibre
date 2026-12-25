import { useSyncExternalStore } from "react";
import type { AuthResponse } from "@/types/api";

export type Session = AuthResponse;

const TOKEN_KEY = "creneaulibre.token";
const CLINIC_KEY = "creneaulibre.clinicId";
const EMAIL_KEY = "creneaulibre.email";

const listeners = new Set<() => void>();
/**
 * Session de la page courante, conservée même si localStorage est bloqué.
 * undefined : pas encore lue ; null : aucune session.
 */
let current: Session | null | undefined;

function readStoredSession(): Session | null {
  try {
    const token = localStorage.getItem(TOKEN_KEY);
    const clinicId = Number(localStorage.getItem(CLINIC_KEY));
    const email = localStorage.getItem(EMAIL_KEY);
    if (!token || !email || !Number.isSafeInteger(clinicId) || clinicId <= 0) {
      return null;
    }
    return { token, clinicId, email };
  } catch {
    return null;
  }
}

function notify() {
  listeners.forEach((listener) => listener());
}

export function getSession(): Session | null {
  if (current === undefined) current = readStoredSession();
  return current;
}

export function saveSession({ token, clinicId, email }: AuthResponse): void {
  current = { token, clinicId, email };
  try {
    // Le jeton est retiré d'abord et écrit en dernier : un autre onglet ne peut
    // pas lire un jeton associé à la clinique d'une session précédente.
    localStorage.removeItem(TOKEN_KEY);
    localStorage.setItem(CLINIC_KEY, String(clinicId));
    localStorage.setItem(EMAIL_KEY, email);
    localStorage.setItem(TOKEN_KEY, token);
  } catch {
    // Stockage bloqué : la session vaut pour la page courante seulement.
  }
  notify();
}

export function clearSession(): void {
  current = null;
  try {
    localStorage.removeItem(TOKEN_KEY);
    localStorage.removeItem(CLINIC_KEY);
    localStorage.removeItem(EMAIL_KEY);
  } catch {
    // Stockage bloqué : rien n'y avait été écrit.
  }
  notify();
}

function handleStorage(event: StorageEvent) {
  // key === null : localStorage.clear() depuis un autre onglet.
  if (event.key !== TOKEN_KEY && event.key !== null) return;
  current = undefined;
  notify();
}

function subscribe(listener: () => void) {
  if (listeners.size === 0) window.addEventListener("storage", handleStorage);
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
    if (listeners.size === 0) {
      window.removeEventListener("storage", handleStorage);
    }
  };
}

function getServerSnapshot(): undefined {
  return undefined;
}

/**
 * undefined côté serveur et pendant l'hydratation : attendre avant de
 * rediriger. Ensuite, la session ou null.
 */
export function useSession(): Session | null | undefined {
  return useSyncExternalStore<Session | null | undefined>(
    subscribe,
    getSession,
    getServerSnapshot,
  );
}
