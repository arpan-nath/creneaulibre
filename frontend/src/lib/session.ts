import type { AuthResponse } from "@/types/api";

export function saveSession({ token, clinicId, email }: AuthResponse): void {
  try {
    localStorage.setItem("creneaulibre.token", token);
    localStorage.setItem("creneaulibre.clinicId", String(clinicId));
    localStorage.setItem("creneaulibre.email", email);
  } catch {
    // Stockage bloqué par le navigateur : la session ne sera pas conservée.
  }
}
