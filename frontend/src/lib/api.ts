import type {
  ApiErrorCode,
  AuthResponse,
  BillingPortalResponse,
  BillingStatusDto,
  CancelSlotResponse,
  CheckoutSessionRequest,
  CheckoutSessionResponse,
  ClaimOfferResponse,
  CreateServiceRequest,
  CreateSlotRequest,
  CreateWaitlistEntryRequest,
  HealthResponse,
  LoginRequest,
  MeResponse,
  PaidPlan,
  PublicClinicDto,
  PublicOfferResponse,
  PublicWaitlistJoinRequest,
  PublicWaitlistJoinResponse,
  RegisterRequest,
  ServiceDto,
  SlotDto,
  SlotOfferDto,
  SlotStatus,
  WaitlistEntryDto,
} from "@/types/api";

const BASE_URL = (
  process.env.NEXT_PUBLIC_API_URL ?? "http://localhost:8080/api"
).replace(/\/+$/, "");

/** Délai maximal d'une requête, lecture du corps comprise. */
const TIMEOUT_MS = 15_000;

export class ApiError extends Error {
  /** Statut HTTP, ou 0 sans réponse complète (réseau, annulation, délai). */
  readonly status: number;
  readonly code: ApiErrorCode | null;

  constructor(
    status: number,
    code: ApiErrorCode | null,
    message: string,
    options?: ErrorOptions,
  ) {
    super(message, options);
    this.name = "ApiError";
    this.status = status;
    this.code = code;
  }
}

/** The request was refused before being processed: it is safe to retry. */
export function isRateLimited(error: unknown): boolean {
  return error instanceof ApiError && error.status === 429;
}

interface RequestOptions {
  method?: "GET" | "POST";
  body?: unknown;
  /** The contract defines no body for this response (204). */
  emptyResponse?: boolean;
  cache?: RequestCache;
  signal?: AbortSignal;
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
  return new ApiError(response.status, code, message);
}

async function request<T>(
  path: string,
  {
    method = "GET",
    body,
    emptyResponse = false,
    cache,
    signal,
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

export function getMe(signal?: AbortSignal): Promise<MeResponse> {
  return request("/auth/me", { cache: "no-store", signal });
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

export function listSlotOffers(
  clinicId: number,
  slotId: number,
  signal?: AbortSignal,
): Promise<SlotOfferDto[]> {
  return request(`/clinics/${clinicId}/slots/${slotId}/offers`, {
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

// Billing (session cookie)
export function getBilling(
  clinicId: number,
  signal?: AbortSignal,
): Promise<BillingStatusDto> {
  return request(`/clinics/${clinicId}/billing`, { cache: "no-store", signal });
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
