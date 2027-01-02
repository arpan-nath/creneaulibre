/** Types aligned with docs/API_CONTRACT.md (v1.5). */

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

/** OWNER has full access. STAFF cannot manage billing, the team or the feed. */
export type UserRole = "OWNER" | "STAFF";

export interface AuthResponse {
  /** For non-browser clients. The frontend uses the cookie, never this value. */
  token: string;
  clinicId: number;
  clinicSlug: string;
  clinicName: string;
  email: string;
  role: UserRole;
}

export type SubscriptionPlan = "TRIAL" | "SOLO" | "CLINIC";

export type SubscriptionStatus =
  | "TRIALING"
  | "ACTIVE"
  | "PAST_DUE"
  | "CANCELED";

export interface MeResponse {
  clinicId: number;
  clinicSlug: string;
  clinicName: string;
  email: string;
  /** Always set: getMe() normalizes a missing or unknown role. */
  role: UserRole;
  subscriptionPlan: SubscriptionPlan;
  subscriptionStatus: SubscriptionStatus;
  trialEndsAt: IsoDateString | null;
  /** Contact details of the clinic, null when not provided (section 13). */
  address: string | null;
  phone: string | null;
  /** The clinic is exempt from trial and subscription. Same for OWNER and STAFF. */
  adminAccount: boolean;
}

/** As received: an older backend may omit adminAccount or send null. */
export type RawAdminAccountResponse<T extends { adminAccount: boolean }> = Omit<
  T,
  "adminAccount"
> & { adminAccount?: boolean | null };

export type MeApiResponse = RawAdminAccountResponse<MeResponse>;

// 3. Services
export interface ServiceDto {
  id: number;
  clinicId: number;
  name: string;
  durationMinutes: number;
  /** Price in CAD cents; null or absent when the clinic gave none. */
  priceCents?: number | null;
}

export interface CreateServiceRequest {
  name: string;
  durationMinutes: number;
  priceCents?: number | null;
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

export interface CancelPreviewRecipientDto {
  waitlistEntryId: number;
  patientName: string;
  channel: NotifyChannel;
}

/** Who a cancellation would notify if it was made now. */
export interface CancelPreviewResponse {
  slotId: number;
  serviceId: number;
  serviceName: string;
  /** Size of the later waves only: a cancellation notifies everyone eligible. */
  waveSize: number;
  totalEligible: number;
  recipients: CancelPreviewRecipientDto[];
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

// Delivery tracking of the notifications of a slot
export type DeliveryChannel = "SMS" | "EMAIL";

export type DeliveryStatus =
  | "PENDING"
  | "SENT"
  | "DELIVERED"
  | "FAILED"
  | "CANCELLED";

export interface DeliveryItem {
  id: number;
  channel: DeliveryChannel;
  recipient: {
    displayName: string;
    /** Already masked by the API. */
    maskedContact: string;
  };
  status: DeliveryStatus;
  updatedAt: IsoDateString;
  /**
   * Numeric code of the carrier, sent as a string of 1 to 8 digits (e.g. "30003"):
   * never shown. Only present for a FAILED SMS when the carrier gave a code.
   */
  errorCode?: string;
}

/** Has no count of the cancelled notifications, which are only listed in items. */
export interface DeliverySummary {
  pending: number;
  sent: number;
  delivered: number;
  failed: number;
}

export interface SlotDeliveriesResponse {
  summary?: DeliverySummary;
  items: DeliveryItem[];
}

// 5. Liste d'attente
export type NotifyChannel = "EMAIL" | "SMS" | "BOTH";

export type WaitlistStatus = "WAITING" | "NOTIFIED" | "CLAIMED" | "CANCELLED";

/** Consent of a patient for one channel. Only OK allows a message. */
export type ChannelConsentStatus =
  | "OK"
  | "NO_CONSENT"
  | "OPTED_OUT"
  /** The channel cannot be used: the reason is never given nor shown. */
  | "UNAVAILABLE"
  | "NOT_PROVIDED";

/** A single channel, unlike NotifyChannel. */
export type ConsentChannel = Exclude<NotifyChannel, "BOTH">;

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
  /** Read both through channelConsent(): one that is missing is unknown. */
  smsStatus?: ChannelConsentStatus | null;
  emailStatus?: ChannelConsentStatus | null;
}

/** Courriel et téléphone sont optionnels car NULL est permis dans le schéma. */
export interface CreateWaitlistEntryRequest {
  serviceId: number;
  patientName: string;
  patientEmail?: string;
  patientPhone?: string;
  notifyChannel: NotifyChannel;
  /** The clinic attests the consent of the patient for each contact it sends. */
  smsConsentAttested?: true;
  emailConsentAttested?: true;
}

export interface AttestConsentRequest {
  channel: ConsentChannel;
  consentAttested: true;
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
  /** CAD cents. Only shown when the API provides it. */
  priceCents?: number | null;
  clinicAddress?: string | null;
  clinicPhone?: string | null;
}

export interface ClaimOfferResponse {
  status: "CLAIMED";
  slotId: number;
  startsAt: IsoDateString;
  clinicName: string;
  clinicAddress?: string | null;
  clinicPhone?: string | null;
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

/** Public email unsubscribe (section 8): same answer to GET and POST. */
export interface PublicUnsubscribeDto {
  clinicName: string;
  emailUnsubscribed: boolean;
}

/** 202: recorded and already refuses emails, but not applied yet. */
export interface PublicUnsubscribeRecordedDto {
  code: "UNSUBSCRIBE_RECORDED_PENDING";
  message: string;
}

export type PublicUnsubscribeAnswer = PublicUnsubscribeDto | PublicUnsubscribeRecordedDto;

// 9. Billing and Stripe subscriptions
/** Plans that can be bought through Stripe Checkout. */
export type PaidPlan = Exclude<SubscriptionPlan, "TRIAL">;

export interface BillingStatusDto {
  plan: SubscriptionPlan;
  status: SubscriptionStatus;
  trialEndsAt: IsoDateString | null;
  currentPeriodEnd: IsoDateString | null;
  stripeConfigured: boolean;
  hasCustomer: boolean;
  activeWaitlistCount: number;
  filledSlotsThisMonth: number;
  /** CAD cents. Absent from an API older than Phase 4. */
  savedRevenueCentsThisMonth?: number | null;
  /** The clinic is exempt from trial and subscription. Same for OWNER and STAFF. */
  adminAccount: boolean;
}

export type BillingApiResponse = RawAdminAccountResponse<BillingStatusDto>;

export interface CheckoutSessionRequest {
  plan: PaidPlan;
}

export interface CheckoutSessionResponse {
  checkoutUrl: string;
}

export interface BillingPortalResponse {
  portalUrl: string;
}

// 10. Staff accounts and team invitations
export type InvitationStatus = "PENDING" | "ACCEPTED" | "REVOKED" | "EXPIRED";

export interface StaffMemberDto {
  id: number;
  email: string;
  role: UserRole;
  createdAt: IsoDateString;
}

/** Invitation as seen by the owner; the invitee gets PublicInvitationDto. */
export interface StaffInvitationDto {
  id: number;
  email: string;
  role: UserRole;
  status: InvitationStatus;
  inviteUrl: string;
  expiresAt: IsoDateString;
  createdAt: IsoDateString;
}

export interface StaffOverviewDto {
  members: StaffMemberDto[];
  /** Always empty for STAFF callers. */
  invitations: StaffInvitationDto[];
}

export interface CreateStaffInvitationRequest {
  email: string;
}

export interface PublicInvitationDto {
  clinicName: string;
  email: string;
  role: UserRole;
  status: InvitationStatus;
  expiresAt: IsoDateString;
}

export interface AcceptInvitationRequest {
  password: string;
}

// 11. Calendar synchronization
export interface CalendarFeedDto {
  feedUrl: string;
  token: string;
  timezone: string;
}

export interface CalendarImportIcsRequest {
  serviceId: number;
  practitionerName?: string;
  /** Raw .ics content, 256 KB at most. */
  icsContent: string;
}

export interface CalendarImportIcsResponse {
  importedCount: number;
  skippedDuplicates: number;
  skippedPast: number;
  slots: SlotDto[];
}

// Audit log (OWNER only)
export type AuditAction =
  | "SLOT_CREATED"
  | "SLOT_UPDATED"
  | "SLOT_DELETED"
  | "SLOT_CANCELLED"
  | "STAFF_INVITED"
  | "STAFF_INVITATION_REVOKED"
  | "STAFF_INVITATION_ACCEPTED"
  | "STAFF_REMOVED"
  | "SERVICE_CREATED"
  | "SERVICE_UPDATED"
  | "SERVICE_PRICE_CHANGED"
  | "SERVICE_DELETED"
  | "WAITLIST_ENTRY_DELETED"
  | "WAITLIST_CONSENT_RECORDED"
  | "WAITLIST_CONSENT_ATTESTED"
  | "WAITLIST_SMS_OPTED_OUT"
  | "WAITLIST_SMS_OPTED_IN"
  | "WAITLIST_SMS_CARRIER_OPT_OUT_21610"
  | "WAITLIST_EMAIL_UNSUBSCRIBED"
  | "CLINIC_CONTACT_UPDATED";

export interface AuditLogItem {
  id: number;
  /** An API newer than this frontend may send other actions. */
  action: AuditAction | (string & {});
  entityType: string;
  entityId: number | null;
  /** The actor fields are null when nobody was signed in, such as a patient. */
  actorUserId: number | null;
  actorEmail: string | null;
  actorRole: UserRole | null;
  metadata: Record<string, unknown> | null;
  createdAt: IsoDateString;
}

export interface AuditLogPageResponse {
  items: AuditLogItem[];
  /** Zero-based. */
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

/** Blank filters are not sent. */
export interface AuditLogParams {
  action?: string;
  entityType?: string;
  /** Both bounds are inclusive instants. */
  from?: IsoDateString;
  to?: IsoDateString;
  /** Zero-based. */
  page?: number;
  size?: number;
}

// 13. Clinic contact details (OWNER only)
/** An absent field is left unchanged, a null or blank one is cleared. */
export interface ClinicContactRequest {
  address?: string | null;
  phone?: string | null;
}

export interface ClinicContactResponse {
  clinicId: number;
  address: string | null;
  phone: string | null;
}

// 14. Admin statistics (404 unless the signed-in user is an admin)
export interface AdminClinicStats {
  id: number;
  name: string;
  slug: string;
  createdAt: IsoDateString;
  /** Null without a subscription, like its status. */
  plan: SubscriptionPlan | null;
  subscriptionStatus: SubscriptionStatus | null;
  users: number;
  services: number;
  slots: number;
  waitlistEntries: number;
  offersSent: number;
  offersClaimed: number;
  /** Never null: at least the creation of the clinic. */
  lastActivityAt: IsoDateString;
}

export interface AdminDailySessions {
  /** Calendar day in Toronto, ex. "2026-12-30". */
  date: string;
  sessions: number;
}

export type AdminStatsWindow = "7d" | "30d";
export type AdminLeadTimeBucket = "LT_2H" | "H2_6" | "H6_24" | "GE_24H";

export interface AdminSmsLatency {
  window: AdminStatsWindow;
  count: number;
  p50Ms: number | null;
  p95Ms: number | null;
  /** 0 to 100, like every percentage of the admin statistics. */
  under30sPct: number | null;
  failedPct: number | null;
  queueP50Ms: number | null;
  queueP95Ms: number | null;
  carrierP50Ms: number | null;
  carrierP95Ms: number | null;
  unresolvedCount: number;
}

export interface AdminFillByHour {
  hour: number;
  cancelled: number;
  filled: number;
  fillRatePct: number | null;
}

export interface AdminFillByLeadTime {
  bucket: AdminLeadTimeBucket;
  cancelled: number;
  filled: number;
  fillRatePct: number | null;
  eligibleCancelled: number;
}

export interface AdminFillByCancellation {
  window: AdminStatsWindow;
  totalCancelled: number;
  filled: number;
  unfilled: number;
  fillRatePct: number | null;
  byHour: AdminFillByHour[];
  byLeadTime: AdminFillByLeadTime[];
  fillRateGe2hPct: number | null;
  eligibleCancelled: number;
  fillRateGe2hEligiblePct: number | null;
}

export interface AdminStatsResponse {
  generatedAt: IsoDateString;
  totals: {
    realClinics: number;
    internalClinics: number;
    activeDemoClinics: number;
  };
  demoSessions: {
    last7Days: number;
    last30Days: number;
    /**
     * Always 30 consecutive days in ascending order, ending today in Toronto,
     * with 0 for the days without a session.
     */
    daily: AdminDailySessions[];
  };
  /** Both lists: latest activity first, then highest id. */
  realClinics: AdminClinicStats[];
  internalClinics: AdminClinicStats[];
  smsLatency: AdminSmsLatency;
  fillByCancellation: AdminFillByCancellation;
}

// Erreurs
export type KnownApiErrorCode =
  // 400
  | "VALIDATION_ERROR"
  | "BAD_REQUEST"
  | "CONSENT_REQUIRED"
  | "INVALID_CONTACT"
  | "INVALID_SIGNATURE"
  // 401
  | "UNAUTHORIZED"
  | "INVALID_CREDENTIALS"
  // 402
  | "SUBSCRIPTION_REQUIRED"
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
  | "CONTACT_NOT_PROVIDED"
  | "CHANNEL_OPTED_OUT"
  | "CHANNEL_UNAVAILABLE"
  | "SLOT_NOT_BOOKED"
  | "SUBSCRIPTION_ALREADY_ACTIVE"
  | "ADMIN_ACCOUNT"
  | "INVITATION_ALREADY_PENDING"
  | "INVITATION_ALREADY_USED"
  // 410
  | "OFFER_EXPIRED"
  | "INVITATION_EXPIRED"
  // 429
  | "TOO_MANY_REQUESTS"
  // 502
  | "BILLING_PROVIDER_ERROR"
  // 503
  | "BILLING_NOT_CONFIGURED"
  | "SERVICE_BUSY";

/** `string & {}` accepte tout code tout en gardant l'autocomplétion. */
export type ApiErrorCode = KnownApiErrorCode | (string & {});

export interface ApiErrorResponse {
  code: ApiErrorCode;
  message: string;
}
