import type {
  AcceptInvitationRequest,
  AdminStatsResponse, AdminStatsWindow,
  ApiErrorCode,
  AttestConsentRequest,
  AuditLogPageResponse,
  AuditLogParams,
  AuthResponse,
  BillingApiResponse,
  BillingPortalResponse,
  BillingStatusDto,
  CalendarFeedDto,
  CalendarImportIcsRequest,
  CalendarImportIcsResponse,
  CancelPreviewResponse,
  CancelSlotResponse,
  ChannelConsentStatus,
  CheckoutSessionRequest,
  CheckoutSessionResponse,
  ClaimOfferResponse,
  ClinicContactRequest,
  ClinicContactResponse,
  ConsentChannel,
  CreateServiceRequest,
  CreateSlotRequest,
  CreateStaffInvitationRequest,
  CreateWaitlistEntryRequest,
  HealthResponse,
  LoginRequest,
  MeApiResponse,
  MeResponse,
  PaidPlan,
  PublicClinicDto,
  PublicInvitationDto,
  PublicOfferResponse,
  PublicUnsubscribeAnswer,
  PublicWaitlistJoinRequest,
  PublicWaitlistJoinResponse,
  RegisterRequest,
  ServiceDto,
  SlotDeliveriesResponse,
  SlotDto,
  SlotOfferDto,
  SlotStatus,
  StaffInvitationDto,
  StaffOverviewDto,
  WaitlistEntryDto,
} from "@/types/api";
import { buildAuditLogQuery } from "./audit";

const BASE_URL = (
  process.env.NEXT_PUBLIC_API_URL ?? "http://localhost:8080/api"
).replace(/\/+$/, "");

/** Délai maximal d'une requête, lecture du corps comprise. */
const TIMEOUT_MS = 15_000;

/** Longest wait accepted from Retry-After. */
const MAX_RETRY_AFTER_SECONDS = 30;

/** Wait before reading again when a busy API gives no delay. */
export const DEFAULT_BUSY_DELAY_MS = 2_500;

/** Same after a rate limit, which takes longer to end. */
export const DEFAULT_RATE_LIMIT_DELAY_MS = 30_000;

interface ApiErrorOptions extends ErrorOptions {
  retryAfterSeconds?: number | null;
}

export class ApiError extends Error {
  /** Statut HTTP, ou 0 sans réponse complète (réseau, annulation, délai). */
  readonly status: number;
  readonly code: ApiErrorCode | null;
  /** Delay asked by the API (Retry-After, 30 s at most), or null without a valid one. */
  readonly retryAfterSeconds: number | null;

  constructor(
    status: number,
    code: ApiErrorCode | null,
    message: string,
    options?: ApiErrorOptions,
  ) {
    super(message, options);
    this.name = "ApiError";
    this.status = status;
    this.code = code;
    this.retryAfterSeconds = options?.retryAfterSeconds ?? null;
  }
}

/** The request was refused before being processed: it is safe to retry. */
export function isRateLimited(error: unknown): boolean {
  return error instanceof ApiError && error.status === 429;
}

/**
 * The API is overloaded. Told by the code: billing answers 503 too. Unlike a
 * rate limit, the request may have been processed: read the current state
 * before repeating one that creates or claims something.
 */
export function isServiceBusy(error: unknown): boolean {
  return error instanceof ApiError && error.code === "SERVICE_BUSY";
}

/** How long to leave the API alone after a SERVICE_BUSY or a rate limit. */
export function busyDelayMs(error: unknown): number {
  const seconds = error instanceof ApiError ? error.retryAfterSeconds : null;
  if (seconds !== null) return seconds * 1000;
  return isRateLimited(error)
    ? DEFAULT_RATE_LIMIT_DELAY_MS
    : DEFAULT_BUSY_DELAY_MS;
}

/**
 * The contact that the API refused with INVALID_CONTACT, or null for any other
 * error. Only the message, always in French, tells which one it is. If it names
 * no contact of the request, the phone comes first, as in the checks of the API.
 */
export function rejectedContact(
  error: unknown,
  sent: { patientPhone?: string; patientEmail?: string },
): ConsentChannel | null {
  if (!(error instanceof ApiError) || error.code !== "INVALID_CONTACT") {
    return null;
  }
  const { patientPhone, patientEmail } = sent;
  if (patientPhone && error.message === "Le téléphone du patient est invalide.") {
    return "SMS";
  }
  if (patientEmail && error.message === "Le courriel du patient est invalide.") {
    return "EMAIL";
  }
  if (patientPhone) return "SMS";
  return patientEmail ? "EMAIL" : null;
}

interface RequestOptions {
  method?: "GET" | "POST" | "PUT" | "PATCH" | "DELETE";
  body?: unknown;
  /** The contract defines no body for this response (204). */
  emptyResponse?: boolean;
  cache?: RequestCache;
  signal?: AbortSignal;
  /** Gives the status of a successful response to callers that must tell them apart. */
  onSuccessStatus?: (status: number) => void;
}

/** Équivalent de AbortSignal.any pour les navigateurs qui ne l'ont pas. */
function anySignal(signals: AbortSignal[]): AbortSignal {
  if (typeof AbortSignal.any === "function") return AbortSignal.any(signals);

  const controller = new AbortController();
  for (const signal of signals) {
    if (signal.aborted) {
      controller.abort(signal.reason);
      break;
    }
    signal.addEventListener("abort", () => controller.abort(signal.reason), {
      once: true,
      signal: controller.signal,
    });
  }
  return controller.signal;
}

/** Seconds only, the form that the API sends: an HTTP date gives null. */
function parseRetryAfter(header: string | null): number | null {
  const value = header?.trim() ?? "";
  if (!/^\d+$/.test(value)) return null;
  return Math.min(Number(value), MAX_RETRY_AFTER_SECONDS);
}

async function toApiError(
  response: Response,
  signal: AbortSignal,
): Promise<ApiError> {
  let code: string | null = null;
  let message = `Request failed with status ${response.status}`;
  try {
    const body: unknown = await response.json();
    if (typeof body === "object" && body !== null) {
      if ("code" in body && typeof body.code === "string") code = body.code;
      if ("message" in body && typeof body.message === "string") {
        message = body.message;
      }
    }
  } catch (cause) {
    // Lecture interrompue : request() distingue le délai de l'annulation.
    if (signal.aborted) throw cause;
    // Corps absent ou non JSON : on garde le message générique.
  }
  return new ApiError(response.status, code, message, {
    retryAfterSeconds: parseRetryAfter(response.headers.get("Retry-After")),
  });
}

async function request<T>(
  path: string,
  {
    method = "GET",
    body,
    emptyResponse = false,
    cache,
    signal,
    onSuccessStatus,
  }: RequestOptions = {},
): Promise<T> {
  const headers: Record<string, string> = { Accept: "application/json" };
  if (body !== undefined) headers["Content-Type"] = "application/json";

  const timeout = AbortSignal.timeout(TIMEOUT_MS);
  const combined = signal ? anySignal([signal, timeout]) : timeout;

  try {
    const response = await fetch(`${BASE_URL}${path}`, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
      cache,
      // The session lives in an HttpOnly cookie set by the API.
      credentials: "include",
      signal: combined,
    });

    if (!response.ok) throw await toApiError(response, combined);

    onSuccessStatus?.(response.status);
    const text = await response.text();
    if (emptyResponse && !text.trim()) return undefined as T;

    try {
      // An empty body where data is expected is reported as an ApiError too.
      return JSON.parse(text) as T;
    } catch (cause) {
      throw new ApiError(response.status, null, "Invalid JSON response", {
        cause,
      });
    }
  } catch (cause) {
    if (cause instanceof ApiError) throw cause;
    if (timeout.aborted && !signal?.aborted) {
      throw new ApiError(
        0,
        "TIMEOUT",
        `Request timed out after ${TIMEOUT_MS} ms`,
        { cause },
      );
    }
    throw new ApiError(0, null, "Network error", { cause });
  }
}

// Santé
export function getHealth(): Promise<HealthResponse> {
  return request("/health");
}

// Authentification
export function registerClinic(body: RegisterRequest): Promise<AuthResponse> {
  return request("/auth/register", { method: "POST", body });
}

export function loginClinic(body: LoginRequest): Promise<AuthResponse> {
  return request("/auth/login", { method: "POST", body });
}

/**
 * Creates an isolated demo clinic. The request has no body, and the response
 * also sets the session cookie.
 */
export function loginDemo(signal?: AbortSignal): Promise<AuthResponse> {
  return request("/auth/demo", { method: "POST", signal });
}

function normalizeAdminAccountFlag(
  raw: MeApiResponse | BillingApiResponse,
): boolean {
  if (typeof raw !== "object" || raw === null) {
    throw new ApiError(200, null, "Invalid adminAccount in API response");
  }
  const flag: unknown = raw.adminAccount;
  // The frontend can be deployed before the backend sends this field.
  if (flag === undefined || flag === null) return false;
  if (typeof flag === "boolean") return flag;
  throw new ApiError(200, null, "Invalid adminAccount in API response");
}

export async function getMe(signal?: AbortSignal): Promise<MeResponse> {
  const me = await request<MeApiResponse>("/auth/me", {
    cache: "no-store",
    signal,
  });
  const adminAccount = normalizeAdminAccountFlag(me);
  // An API older than v1.5 sends no role: its only users are owners. The role
  // only adapts the interface, the API enforces the permissions.
  return {
    ...me,
    role: me.role === "STAFF" ? "STAFF" : "OWNER",
    address: me.address ?? null,
    phone: me.phone ?? null,
    adminAccount,
  };
}

export function logout(signal?: AbortSignal): Promise<void> {
  return request("/auth/logout", {
    method: "POST",
    emptyResponse: true,
    signal,
  });
}

// Offres publiques
export function getPublicOffer(
  token: string,
  signal?: AbortSignal,
): Promise<PublicOfferResponse> {
  return request(`/public/offers/${encodeURIComponent(token)}`, {
    cache: "no-store",
    signal,
  });
}

export function claimOffer(token: string): Promise<ClaimOfferResponse> {
  return request(`/public/offers/${encodeURIComponent(token)}/claim`, {
    method: "POST",
    cache: "no-store",
  });
}

/** Calendar file of a claimed offer, meant for a plain link. */
export function getOfferCalendarIcsUrl(token: string): string {
  return `${BASE_URL}/public/offers/${encodeURIComponent(token)}/calendar.ics`;
}

// Inscription publique à la liste d'attente
export function getPublicClinic(
  slug: string,
  signal?: AbortSignal,
): Promise<PublicClinicDto> {
  return request(`/public/clinics/${encodeURIComponent(slug)}`, {
    cache: "no-store",
    signal,
  });
}

export function joinPublicWaitlist(
  slug: string,
  body: PublicWaitlistJoinRequest,
  signal?: AbortSignal,
): Promise<PublicWaitlistJoinResponse> {
  return request(`/public/clinics/${encodeURIComponent(slug)}/waitlist`, {
    method: "POST",
    body,
    signal,
  });
}

// Public email unsubscribe. The token identifies the patient and the clinic.
function parseUnsubscribeAnswer(
  status: number,
  body: unknown,
  method: "GET" | "POST",
): PublicUnsubscribeAnswer {
  if (typeof body === "object" && body !== null && !Array.isArray(body)) {
    const b = body as Record<string, unknown>;
    if (status === 202) {
      if (
        b.code === "UNSUBSCRIBE_RECORDED_PENDING" &&
        typeof b.message === "string" &&
        Object.keys(b).length === 2
      ) {
        return { code: b.code, message: b.message };
      }
    } else if (
      status === 200 &&
      typeof b.clinicName === "string" &&
      typeof b.emailUnsubscribed === "boolean" &&
      !("code" in b) &&
      (method === "GET" || b.emailUnsubscribed === true)
    ) {
      return { clinicName: b.clinicName, emailUnsubscribed: b.emailUnsubscribed };
    }
  }
  throw new ApiError(status, null, "Invalid unsubscribe response");
}

async function unsubscribeRequest(
  token: string,
  method: "GET" | "POST",
  signal?: AbortSignal,
): Promise<PublicUnsubscribeAnswer> {
  let status = 0;
  const body = await request<unknown>(
    "/public/unsubscribe/" + encodeURIComponent(token),
    {
      ...(method === "GET" ? { cache: "no-store" as const } : { method }),
      signal,
      onSuccessStatus: (value) => {
        status = value;
      },
    },
  );
  return parseUnsubscribeAnswer(status, body, method);
}

/** Read-only: mail scanners open links, so nothing changes before the POST. */
export function getUnsubscribe(
  token: string,
  signal?: AbortSignal,
): Promise<PublicUnsubscribeAnswer> {
  return unsubscribeRequest(token, "GET", signal);
}

/** Idempotent: safe to send again. */
export function unsubscribeEmail(
  token: string,
  signal?: AbortSignal,
): Promise<PublicUnsubscribeAnswer> {
  return unsubscribeRequest(token, "POST", signal);
}

// Services (session cookie)
export function getServices(
  clinicId: number,
  signal?: AbortSignal,
): Promise<ServiceDto[]> {
  return request(`/clinics/${clinicId}/services`, { signal });
}

export function createService(
  clinicId: number,
  body: CreateServiceRequest,
  signal?: AbortSignal,
): Promise<ServiceDto> {
  return request(`/clinics/${clinicId}/services`, {
    method: "POST",
    body,
    signal,
  });
}

/** Replaces the whole service: a price left out is removed. */
export function updateService(
  clinicId: number,
  serviceId: number,
  body: CreateServiceRequest,
  signal?: AbortSignal,
): Promise<ServiceDto> {
  return request(`/clinics/${clinicId}/services/${serviceId}`, {
    method: "PUT",
    body,
    signal,
  });
}

// Slots (session cookie)
export function listSlots(
  clinicId: number,
  status?: SlotStatus,
  signal?: AbortSignal,
): Promise<SlotDto[]> {
  const query = status ? `?status=${status}` : "";
  return request(`/clinics/${clinicId}/slots${query}`, { signal });
}

export function createSlot(
  clinicId: number,
  body: CreateSlotRequest,
  signal?: AbortSignal,
): Promise<SlotDto> {
  return request(`/clinics/${clinicId}/slots`, {
    method: "POST",
    body,
    signal,
  });
}

export function cancelSlot(
  clinicId: number,
  slotId: number,
  signal?: AbortSignal,
): Promise<CancelSlotResponse> {
  return request(`/clinics/${clinicId}/slots/${slotId}/cancel`, {
    method: "POST",
    signal,
  });
}

/** Read-only: tells who cancelSlot() would notify. */
export function getCancelPreview(
  clinicId: number,
  slotId: number,
  signal?: AbortSignal,
): Promise<CancelPreviewResponse> {
  return request(`/clinics/${clinicId}/slots/${slotId}/cancel-preview`, {
    cache: "no-store",
    signal,
  });
}

export function listSlotOffers(
  clinicId: number,
  slotId: number,
  signal?: AbortSignal,
): Promise<SlotOfferDto[]> {
  return request(`/clinics/${clinicId}/slots/${slotId}/offers`, {
    signal,
  });
}

/** The session gives the clinic: 404 for a slot of another one. */
export function getSlotDeliveries(
  slotId: number,
  signal?: AbortSignal,
): Promise<SlotDeliveriesResponse> {
  return request(`/slots/${encodeURIComponent(slotId)}/deliveries`, {
    cache: "no-store",
    signal,
  });
}

// Waitlist (session cookie)
export function listWaitlist(
  clinicId: number,
  signal?: AbortSignal,
): Promise<WaitlistEntryDto[]> {
  return request(`/clinics/${clinicId}/waitlist`, { signal });
}

export function createWaitlistEntry(
  clinicId: number,
  body: CreateWaitlistEntryRequest,
  signal?: AbortSignal,
): Promise<WaitlistEntryDto> {
  return request(`/clinics/${clinicId}/waitlist`, {
    method: "POST",
    body,
    signal,
  });
}

export function cancelWaitlistEntry(
  clinicId: number,
  entryId: number,
  signal?: AbortSignal,
): Promise<WaitlistEntryDto> {
  return request(`/clinics/${clinicId}/waitlist/${entryId}/cancel`, {
    method: "POST",
    signal,
  });
}

/**
 * Refused with 409 for a channel the patient opted out of, a missing contact or
 * an entry that is no longer active: the code tells them apart.
 */
export function attestWaitlistConsent(
  clinicId: number,
  entryId: number,
  channel: ConsentChannel,
  signal?: AbortSignal,
): Promise<WaitlistEntryDto> {
  const body: AttestConsentRequest = { channel, consentAttested: true };
  return request(`/clinics/${clinicId}/waitlist/${entryId}/consent`, {
    method: "POST",
    body,
    signal,
  });
}

const CONSENT_STATUSES: readonly string[] = [
  "OK",
  "NO_CONSENT",
  "OPTED_OUT",
  "UNAVAILABLE",
  "NOT_PROVIDED",
] satisfies ChannelConsentStatus[];

/**
 * Consent of an entry for one channel, or null when it is unknown: a status that
 * is missing or new to this frontend never counts as a consent.
 */
export function channelConsent(
  entry: WaitlistEntryDto,
  channel: ConsentChannel,
): ChannelConsentStatus | null {
  const [status, contact] =
    channel === "SMS"
      ? [entry.smsStatus, entry.patientPhone]
      : [entry.emailStatus, entry.patientEmail];
  if (status != null && CONSENT_STATUSES.includes(status)) return status;
  return contact ? null : "NOT_PROVIDED";
}

// Billing (session cookie)
export async function getBilling(
  clinicId: number,
  signal?: AbortSignal,
): Promise<BillingStatusDto> {
  const billing = await request<BillingApiResponse>(`/clinics/${clinicId}/billing`, { cache: "no-store", signal });
  return {
    ...billing,
    adminAccount: normalizeAdminAccountFlag(billing),
  };
}

export function createCheckoutSession(
  clinicId: number,
  plan: PaidPlan,
  signal?: AbortSignal,
): Promise<CheckoutSessionResponse> {
  const body: CheckoutSessionRequest = { plan };
  return request(`/clinics/${clinicId}/billing/checkout`, {
    method: "POST",
    body,
    signal,
  });
}

export function createBillingPortalSession(
  clinicId: number,
  signal?: AbortSignal,
): Promise<BillingPortalResponse> {
  return request(`/clinics/${clinicId}/billing/portal`, {
    method: "POST",
    signal,
  });
}

// Team (session cookie)
export function getStaff(
  clinicId: number,
  signal?: AbortSignal,
): Promise<StaffOverviewDto> {
  return request(`/clinics/${clinicId}/staff`, { cache: "no-store", signal });
}

export function createStaffInvitation(
  clinicId: number,
  email: string,
  signal?: AbortSignal,
): Promise<StaffInvitationDto> {
  const body: CreateStaffInvitationRequest = { email };
  return request(`/clinics/${clinicId}/staff/invitations`, {
    method: "POST",
    body,
    signal,
  });
}

export function revokeStaffInvitation(
  clinicId: number,
  invitationId: number,
  signal?: AbortSignal,
): Promise<void> {
  return request(`/clinics/${clinicId}/staff/invitations/${invitationId}`, {
    method: "DELETE",
    emptyResponse: true,
    signal,
  });
}

export function removeStaffMember(
  clinicId: number,
  userId: number,
  signal?: AbortSignal,
): Promise<void> {
  return request(`/clinics/${clinicId}/staff/${userId}`, {
    method: "DELETE",
    emptyResponse: true,
    signal,
  });
}

// Public invitations
export function getPublicInvitation(
  token: string,
  signal?: AbortSignal,
): Promise<PublicInvitationDto> {
  return request(`/public/invitations/${encodeURIComponent(token)}`, {
    cache: "no-store",
    signal,
  });
}

/** On success, the response also sets the session cookie. */
export function acceptPublicInvitation(
  token: string,
  body: AcceptInvitationRequest,
  signal?: AbortSignal,
): Promise<AuthResponse> {
  return request(`/public/invitations/${encodeURIComponent(token)}/accept`, {
    method: "POST",
    body,
    signal,
  });
}

// Calendar (session cookie)
export function getCalendarFeed(
  clinicId: number,
  signal?: AbortSignal,
): Promise<CalendarFeedDto> {
  return request(`/clinics/${clinicId}/calendar`, {
    cache: "no-store",
    signal,
  });
}

export function rotateCalendarFeedToken(
  clinicId: number,
  signal?: AbortSignal,
): Promise<CalendarFeedDto> {
  return request(`/clinics/${clinicId}/calendar/rotate-token`, {
    method: "POST",
    signal,
  });
}

export function importCalendarIcs(
  clinicId: number,
  body: CalendarImportIcsRequest,
  signal?: AbortSignal,
): Promise<CalendarImportIcsResponse> {
  return request(`/clinics/${clinicId}/calendar/import-ics`, {
    method: "POST",
    body,
    signal,
  });
}

// Clinic contact details (session cookie, OWNER only: 403 for STAFF)
export function updateClinicContact(
  clinicId: number,
  body: ClinicContactRequest,
  signal?: AbortSignal,
): Promise<ClinicContactResponse> {
  return request(`/clinics/${clinicId}/contact`, {
    method: "PATCH",
    body,
    signal,
  });
}

// Audit log (session cookie, OWNER only: 403 for STAFF)
export function getAuditLogs(
  params: AuditLogParams = {},
  signal?: AbortSignal,
): Promise<AuditLogPageResponse> {
  return request(`/v1/audit-logs?${buildAuditLogQuery(params)}`, {
    cache: "no-store",
    signal,
  });
}

// Admin statistics (session cookie, admins only: 404 for anyone else)
export function getAdminStats(
  signal?: AbortSignal,
  window: AdminStatsWindow = "7d",
): Promise<AdminStatsResponse> {
  return request("/admin/stats?window=" + encodeURIComponent(window), {
    cache: "no-store",
    signal,
  });
}
