import { dictionaries, type Lang } from "@/i18n/dictionaries";
import type { AuditAction, AuditLogItem, AuditLogParams } from "@/types/api";
import { formatDateTime, torontoDayEndUtc, torontoDayStartUtc } from "./datetime";

export const AUDIT_PAGE_SIZE = 25;

/** Shown instead of a missing value. */
const NONE = "—";

/**
 * Order of the action filter. Only the actions the backend emits: the others
 * still have a label and a tone, in case the log contains one.
 */
export const AUDIT_ACTIONS = [
  "SLOT_CREATED",
  "SLOT_CANCELLED",
  "SERVICE_CREATED",
  "SERVICE_UPDATED",
  "SERVICE_PRICE_CHANGED",
  "STAFF_INVITED",
  "STAFF_INVITATION_ACCEPTED",
  "STAFF_INVITATION_REVOKED",
  "STAFF_REMOVED",
  "WAITLIST_CONSENT_RECORDED",
  "WAITLIST_CONSENT_ATTESTED",
  "WAITLIST_SMS_OPTED_OUT",
  "WAITLIST_SMS_OPTED_IN",
  "WAITLIST_SMS_CARRIER_OPT_OUT_21610",
  "WAITLIST_EMAIL_UNSUBSCRIBED",
  "WAITLIST_ENTRY_DELETED",
  "CLINIC_CONTACT_UPDATED",
] as const satisfies readonly AuditAction[];

/** Order of the entity type filter. */
export const AUDIT_ENTITY_TYPES = [
  "SLOT",
  "SERVICE",
  "STAFF_INVITATION",
  "USER",
  "WAITLIST_ENTRY",
  "CLINIC",
] as const;

/** Own keys only: a raw value could be named like an Object.prototype member. */
function lookup<T>(values: Record<string, T>, key: string): T | undefined {
  return Object.hasOwn(values, key) ? values[key] : undefined;
}

/** An unknown action is shown as sent by the API. */
export function auditActionLabel(
  action: AuditLogItem["action"],
  lang: Lang,
): string {
  const labels: Record<AuditAction, string> = dictionaries[lang].audit.actions;
  return lookup(labels, action) ?? action;
}

export type AuditTone = "neutral" | "warning" | "success" | "danger" | "muted";

const TONES: Record<AuditAction, AuditTone> = {
  SLOT_CREATED: "success",
  SLOT_UPDATED: "neutral",
  SLOT_DELETED: "danger",
  SLOT_CANCELLED: "danger",
  STAFF_INVITED: "neutral",
  STAFF_INVITATION_REVOKED: "danger",
  STAFF_INVITATION_ACCEPTED: "success",
  STAFF_REMOVED: "danger",
  SERVICE_CREATED: "success",
  SERVICE_UPDATED: "neutral",
  SERVICE_PRICE_CHANGED: "warning",
  SERVICE_DELETED: "danger",
  WAITLIST_ENTRY_DELETED: "danger",
  WAITLIST_CONSENT_RECORDED: "success",
  WAITLIST_CONSENT_ATTESTED: "success",
  WAITLIST_SMS_OPTED_OUT: "danger",
  // Not a success: START does not give a consent.
  WAITLIST_SMS_OPTED_IN: "neutral",
  WAITLIST_SMS_CARRIER_OPT_OUT_21610: "danger",
  WAITLIST_EMAIL_UNSUBSCRIBED: "danger",
  CLINIC_CONTACT_UPDATED: "neutral",
};

export function auditActionTone(action: AuditLogItem["action"]): AuditTone {
  return lookup(TONES, action) ?? "muted";
}

/** Who did it: an account or, without one, what the source tells. */
export function auditActorLabel(
  {
    action,
    actorEmail,
    metadata,
  }: Pick<AuditLogItem, "action" | "actorEmail" | "metadata">,
  lang: Lang,
): string {
  if (actorEmail) return actorEmail;
  const { system, patientStop, patientStart, carrier, patientLink } =
    dictionaries[lang].audit;
  switch (metadata?.source) {
    case "TWILIO_WEBHOOK":
      if (action === "WAITLIST_SMS_OPTED_OUT") return patientStop;
      if (action === "WAITLIST_SMS_OPTED_IN") return patientStart;
      return system;
    case "TWILIO_21610":
      return carrier;
    case "PUBLIC_UNSUBSCRIBE":
      return patientLink;
    default:
      return system;
  }
}

/** An unknown entity type is shown as sent by the API. */
export function auditEntityTypeLabel(entityType: string, lang: Lang): string {
  return lookup(dictionaries[lang].audit.entities, entityType) ?? entityType;
}

/** Ex. "Créneau #12". */
export function formatAuditEntity(
  { entityType, entityId }: Pick<AuditLogItem, "entityType" | "entityId">,
  lang: Lang,
): string {
  const label = auditEntityTypeLabel(entityType, lang);
  return entityId == null ? label : `${label} #${entityId}`;
}

const LOCALES: Record<Lang, string> = { fr: "fr-CA", en: "en-CA" };

/**
 * Price in CAD, always with its cents ("85,00 $", "$85.00") so that two prices
 * compare at a glance. Unlike formatCadCents, a missing one is not 0 $.
 */
export function formatAuditPrice(cents: unknown, lang: Lang): string {
  if (typeof cents !== "number" || !Number.isFinite(cents)) return NONE;
  return new Intl.NumberFormat(LOCALES[lang], {
    style: "currency",
    currency: "CAD",
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  }).format(cents / 100);
}

type FormatValue = (
  value: unknown,
  lang: Lang,
  entityType?: string,
) => string | null;

const asText: FormatValue = (value) =>
  typeof value === "string" ? value.trim() || null : null;

const asDateTime: FormatValue = (value, lang) => {
  const iso = asText(value, lang);
  return iso && formatDateTime(iso, lang);
};

const asStatus: FormatValue = (value, lang, entityType) => {
  const status = asText(value, lang);
  if (!status) return null;
  const { statuses, waitlistStatuses } = dictionaries[lang].audit;
  const labels: Record<string, string> =
    entityType === "WAITLIST_ENTRY"
      ? { ...statuses, ...waitlistStatuses }
      : statuses;
  return lookup(labels, status) ?? status;
};

const asRole: FormatValue = (value, lang) => {
  const { roleOwner, roleStaff } = dictionaries[lang].nav;
  if (value === "OWNER") return roleOwner;
  if (value === "STAFF") return roleStaff;
  return asText(value, lang);
};

const asMinutes: FormatValue = (value, lang) =>
  typeof value === "number"
    ? dictionaries[lang].audit.minutes.replace("{count}", String(value))
    : null;

const asPrice: FormatValue = (value, lang) =>
  typeof value === "number" ? formatAuditPrice(value, lang) : null;

const asSource: FormatValue = (value, lang) => {
  const source = asText(value, lang);
  return source && (lookup(dictionaries[lang].audit.sources, source) ?? source);
};

const asChannel: FormatValue = (value, lang) => {
  const channel = asText(value, lang);
  if (!channel) return null;
  const { audit, dashboard } = dictionaries[lang];
  const names = { SMS: dashboard.badgeSms, EMAIL: dashboard.badgeEmail };
  // A function, because "$" is special in a replacement string.
  return audit.channel.replace(
    "{channel}",
    () => lookup<string>(names, channel) ?? channel,
  );
};

const asOffers: FormatValue = (value, lang) => {
  if (typeof value !== "number") return null;
  const { offersOne, offersMany } = dictionaries[lang].audit;
  // 0 is singular in French, plural in English.
  const one = new Intl.PluralRules(LOCALES[lang]).select(value) === "one";
  return (one ? offersOne : offersMany).replace("{count}", String(value));
};

const asServiceNumber: FormatValue = (value, lang) =>
  typeof value === "number"
    ? dictionaries[lang].audit.serviceNumber.replace("{id}", String(value))
    : null;

/** Metadata worth showing, in display order. The other fields are ignored. */
const DETAILS: readonly [key: string, format: FormatValue][] = [
  ["source", asSource],
  ["channel", asChannel],
  ["serviceName", asText],
  ["serviceId", asServiceNumber],
  ["name", asText],
  ["patientName", asText],
  ["practitionerName", asText],
  ["email", asText],
  ["invitedEmail", asText],
  ["removedEmail", asText],
  ["startsAt", asDateTime],
  ["durationMinutes", asMinutes],
  ["priceCents", asPrice],
  ["status", asStatus],
  ["previousStatus", asStatus],
  ["role", asRole],
  ["removedRole", asRole],
  ["offersCreated", asOffers],
];

/** Fields of SERVICE_UPDATED that come as an old and a new value, if changed. */
const CHANGES: readonly [
  oldKey: string,
  newKey: string,
  format: FormatValue,
][] = [
  ["oldName", "newName", asText],
  ["oldDurationMinutes", "newDurationMinutes", asMinutes],
  ["oldPriceCents", "newPriceCents", asPrice],
];

/** Ex. "Massage · 60 min → 75 min". The name is not repeated if it changed. */
function formatServiceUpdate(
  metadata: NonNullable<AuditLogItem["metadata"]>,
  lang: Lang,
): string[] {
  const changes = CHANGES.filter(
    ([oldKey, newKey]) => oldKey in metadata || newKey in metadata,
  ).map(([oldKey, newKey, format]) => {
    const before = format(metadata[oldKey], lang) ?? NONE;
    const after = format(metadata[newKey], lang) ?? NONE;
    return `${before} → ${after}`;
  });
  const renamed = "oldName" in metadata || "newName" in metadata;
  const service = renamed ? null : asText(metadata.serviceName, lang);
  return service ? [service, ...changes] : changes;
}

/** One-line summary of what an event changed, "—" if there is nothing to say. */
export function formatAuditDetails(
  {
    action,
    entityType,
    metadata,
  }: Pick<AuditLogItem, "action" | "entityType" | "metadata">,
  lang: Lang,
): string {
  if (!metadata) return NONE;

  if (action === "SERVICE_PRICE_CHANGED") {
    const before = formatAuditPrice(metadata.oldPriceCents, lang);
    const after = formatAuditPrice(metadata.newPriceCents, lang);
    const change = `${before} → ${after}`;
    const service = asText(metadata.serviceName, lang);
    if (!service) return change;
    // Functions, because "$" is special in a replacement string.
    return dictionaries[lang].audit.priceChange
      .replace("{change}", () => change)
      .replace("{service}", () => service);
  }

  if (action === "SERVICE_UPDATED") {
    const update = formatServiceUpdate(metadata, lang);
    if (update.length > 0) return update.join(" · ");
  }

  const details = DETAILS.map(([key, format]) =>
    format(metadata[key], lang, entityType),
  );
  // The same value can come under two keys, such as email and invitedEmail.
  return [...new Set(details.filter(Boolean))].join(" · ") || NONE;
}

/** Values of the filter fields, blank when unused. */
export interface AuditFilters {
  action: string;
  entityType: string;
  /** Days in Toronto, "YYYY-MM-DD". */
  from: string;
  to: string;
}

export const NO_AUDIT_FILTERS: AuditFilters = {
  action: "",
  entityType: "",
  from: "",
  to: "",
};

/** Both days are included. A date that is still being typed is ignored. */
export function toAuditLogParams(
  { action, entityType, from, to }: AuditFilters,
  page: number,
): AuditLogParams {
  return {
    action: action || undefined,
    entityType: entityType || undefined,
    from: torontoDayStartUtc(from) ?? undefined,
    to: torontoDayEndUtc(to) ?? undefined,
    page,
    size: AUDIT_PAGE_SIZE,
  };
}

/** Query string without "?". Blank filters are left out. */
export function buildAuditLogQuery({
  action,
  entityType,
  from,
  to,
  page = 0,
  size = AUDIT_PAGE_SIZE,
}: AuditLogParams): string {
  const query = new URLSearchParams();
  for (const [key, value] of Object.entries({ action, entityType, from, to })) {
    if (value) query.set(key, value);
  }
  query.set("page", String(page));
  query.set("size", String(size));
  return query.toString();
}
