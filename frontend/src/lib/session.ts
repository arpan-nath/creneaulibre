import { useSyncExternalStore } from "react";
import type { AuthResponse } from "@/types/api";

export type Session = AuthResponse;

const TOKEN_KEY = "creneaulibre.token";
const CLINIC_KEY = "creneaulibre.clinicId";
const EMAIL_KEY = "creneaulibre.email";
const SLUG_KEY = "creneaulibre.clinicSlug";
const NAME_KEY = "creneaulibre.clinicName";

const listeners = new Set<() => void>();
/**
 * Session de la page courante, conservée même si localStorage est bloqué.
 * undefined : pas encore lue ; null : aucune session.
 */
let current: Session | null | undefined;

/** Champ facultatif : absent, vide ou d'un autre type, il est ignoré. */
function optionalText(value: unknown): string | undefined {
  return typeof value === "string" && value.trim() ? value : undefined;
}

function readStoredSession(): Session | null {
  try {
    const token = localStorage.getItem(TOKEN_KEY);
    const clinicId = Number(localStorage.getItem(CLINIC_KEY));
    const email = localStorage.getItem(EMAIL_KEY);
    if (!token || !email || !Number.isSafeInteger(clinicId) || clinicId <= 0) {
      return null;
    }
    return {
      token,
      clinicId,
      email,
      clinicSlug: optionalText(localStorage.getItem(SLUG_KEY)),
      clinicName: optionalText(localStorage.getItem(NAME_KEY)),
    };
  } catch {
    return null;
  }
}

/** Retire la valeur précédente si la nouvelle session n'en a pas. */
function storeOptional(key: string, value: string | undefined) {
  if (value === undefined) localStorage.removeItem(key);
  else localStorage.setItem(key, value);
}

function notify() {
  listeners.forEach((listener) => listener());
}

export function getSession(): Session | null {
  if (current === undefined) current = readStoredSession();
  return current;
}

export function saveSession(response: AuthResponse): void {
  const { token, clinicId, email } = response;
  const clinicSlug = optionalText(response.clinicSlug);
  const clinicName = optionalText(response.clinicName);
  current = { token, clinicId, email, clinicSlug, clinicName };
  try {
    // Le jeton est retiré d'abord et écrit en dernier : un autre onglet ne peut
    // pas lire un jeton associé à la clinique d'une session précédente.
    localStorage.removeItem(TOKEN_KEY);
    localStorage.setItem(CLINIC_KEY, String(clinicId));
    localStorage.setItem(EMAIL_KEY, email);
    storeOptional(SLUG_KEY, clinicSlug);
    storeOptional(NAME_KEY, clinicName);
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
    localStorage.removeItem(SLUG_KEY);
    localStorage.removeItem(NAME_KEY);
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
