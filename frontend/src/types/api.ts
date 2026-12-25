/** Types alignés sur docs/API_CONTRACT.md (v1.3). */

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
  /** Absents d'un backend antérieur à la v1.3 et des anciennes sessions. */
  clinicSlug?: string;
  clinicName?: string;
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

// 4. Créneaux et offres générées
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

/** Offre vue par la clinique ; la version publique est PublicOfferResponse. */
export interface SlotOfferDto {
  id: number;
  slotId: number;
  waitlistEntryId: number;
  patientName: string;
  notifyChannel: NotifyChannel;
  token: string;
  claimUrl: string;
  status: OfferStatus;
  sentAt: IsoDateString;
  expiresAt: IsoDateString;
  claimedAt: IsoDateString | null;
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

// 8. Inscription publique à la liste d'attente
export interface PublicClinicServiceDto {
  id: number;
  name: string;
  durationMinutes: number;
}

export interface PublicClinicDto {
  clinicName: string;
  clinicSlug: string;
  services: PublicClinicServiceDto[];
}

export interface PublicWaitlistJoinRequest {
  serviceId: number;
  patientName: string;
  patientEmail?: string;
  patientPhone?: string;
  notifyChannel: NotifyChannel;
  /** Consentement explicite (LCAP / Loi 25) : l'API refuse toute autre valeur que true. */
  consent: boolean;
}

export interface PublicWaitlistJoinResponse {
  id: number;
  clinicName: string;
  serviceName: string;
  notifyChannel: NotifyChannel;
  status: "WAITING";
}

// Erreurs
export type KnownApiErrorCode =
  // 400
  | "VALIDATION_ERROR"
  | "BAD_REQUEST"
  // 401
  | "UNAUTHORIZED"
  | "INVALID_CREDENTIALS"
  // 403
  | "FORBIDDEN"
  // 404
  | "NOT_FOUND"
  | "OFFER_NOT_FOUND"
  // 409
  | "CONFLICT"
  | "EMAIL_ALREADY_EXISTS"
  | "CLINIC_SLUG_EXISTS"
  | "SLOT_ALREADY_CLAIMED"
  | "WAITLIST_ENTRY_INELIGIBLE"
  | "WAITLIST_ALREADY_JOINED"
  | "SLOT_NOT_BOOKED"
  // 410
  | "OFFER_EXPIRED";

/** `string & {}` accepte tout code tout en gardant l'autocomplétion. */
export type ApiErrorCode = KnownApiErrorCode | (string & {});

export interface ApiErrorResponse {
  code: ApiErrorCode;
  message: string;
}
