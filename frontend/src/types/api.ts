/** Types alignés sur docs/API_CONTRACT.md (v1.1). */

/** Date ISO-8601 UTC, ex. "2027-01-15T14:30:00Z". */
export type IsoDateString = string;

// 1. Santé
export interface HealthResponse {
  status: "ok";
}

// 2. Authentification clinique
export interface RegisterRequest {
  clinicName: string;
  email: string;
  password: string;
}

export interface LoginRequest {
  email: string;
  password: string;
}

export interface AuthResponse {
  token: string;
  clinicId: number;
  email: string;
}

// 3. Services
export interface ServiceDto {
  id: number;
  clinicId: number;
  name: string;
  durationMinutes: number;
}

export interface CreateServiceRequest {
  name: string;
  durationMinutes: number;
}

// 4. Créneaux
export type SlotStatus = "BOOKED" | "OPEN" | "CLAIMED" | "EXPIRED";

export interface SlotDto {
  id: number;
  clinicId: number;
  serviceId: number;
  practitionerName: string;
  startsAt: IsoDateString;
  endsAt: IsoDateString;
  status: SlotStatus;
}

export interface CreateSlotRequest {
  serviceId: number;
  practitionerName: string;
  startsAt: IsoDateString;
  endsAt: IsoDateString;
}

export interface CancelSlotResponse {
  slot: SlotDto;
  offersSent: number;
}

// 5. Liste d'attente
export type NotifyChannel = "EMAIL" | "SMS" | "BOTH";

export type WaitlistStatus = "WAITING" | "NOTIFIED" | "CLAIMED" | "CANCELLED";

export interface WaitlistEntryDto {
  id: number;
  clinicId: number;
  serviceId: number;
  patientName: string;
  patientEmail: string | null;
  patientPhone: string | null;
  notifyChannel: NotifyChannel;
  status: WaitlistStatus;
  createdAt: IsoDateString;
}

/** Courriel et téléphone sont optionnels car NULL est permis dans le schéma. */
export interface CreateWaitlistEntryRequest {
  serviceId: number;
  patientName: string;
  patientEmail?: string;
  patientPhone?: string;
  notifyChannel: NotifyChannel;
}

// 6. Réclamation publique
export type OfferStatus = "PENDING" | "CLAIMED" | "EXPIRED" | "SUPERSEDED";

export interface PublicOfferResponse {
  token: string;
  status: OfferStatus;
  expiresAt: IsoDateString;
  clinicName: string;
  serviceName: string;
  practitionerName: string;
  startsAt: IsoDateString;
  endsAt: IsoDateString;
}

export interface ClaimOfferResponse {
  status: "CLAIMED";
  slotId: number;
  startsAt: IsoDateString;
  clinicName: string;
}

// Erreurs
export type KnownApiErrorCode =
  | "OFFER_NOT_FOUND"
  | "SLOT_ALREADY_CLAIMED"
  | "OFFER_EXPIRED"
  | "INVALID_CREDENTIALS"
  | "EMAIL_ALREADY_EXISTS"
  | "CLINIC_SLUG_EXISTS"
  | "WAITLIST_ENTRY_INELIGIBLE";

/** `string & {}` accepte tout code tout en gardant l'autocomplétion. */
export type ApiErrorCode = KnownApiErrorCode | (string & {});

export interface ApiErrorResponse {
  code: ApiErrorCode;
  message: string;
}
