import { describe, expect, it } from "vitest";
import type { AuditAction, AuditLogItem } from "@/types/api";
import {
  AUDIT_ACTIONS,
  AUDIT_ENTITY_TYPES,
  auditActionLabel,
  auditActionTone,
  auditActorLabel,
  buildAuditLogQuery,
  formatAuditDetails,
  formatAuditEntity,
  NO_AUDIT_FILTERS,
  toAuditLogParams,
} from "./audit";
import { torontoDayEndUtc, torontoDayStartUtc } from "./datetime";

/** Intl and the French typography use non-breaking spaces. */
function details(
  action: AuditLogItem["action"],
  metadata: AuditLogItem["metadata"],
  lang: "fr" | "en",
  entityType = "SLOT",
) {
  return formatAuditDetails({ action, entityType, metadata }, lang).replace(
    /\s/g,
    " ",
  );
}

describe("formatAuditDetails, SERVICE_PRICE_CHANGED", () => {
  const prices = { oldPriceCents: 8500, newPriceCents: 9500 };
  const named = { ...prices, serviceName: "Massage 60 min" };
  const price = (metadata: AuditLogItem["metadata"], lang: "fr" | "en") =>
    details("SERVICE_PRICE_CHANGED", metadata, lang);

  it("always shows the cents, in the format of the language", () => {
    expect(price(prices, "fr")).toBe("85,00 $ → 95,00 $");
    expect(price(prices, "en")).toBe("$85.00 → $95.00");
    expect(price({ oldPriceCents: 0, newPriceCents: 8550 }, "fr")).toBe(
      "0,00 $ → 85,50 $",
    );
  });

  it("starts with the service name when there is one", () => {
    expect(price(named, "fr")).toBe("Massage 60 min : 85,00 $ → 95,00 $");
    expect(price(named, "en")).toBe("Massage 60 min: $85.00 → $95.00");
  });

  it("keeps special characters of the service name", () => {
    expect(price({ ...prices, serviceName: "Duo $& {change}" }, "en")).toBe(
      "Duo $& {change}: $85.00 → $95.00",
    );
  });

  it("replaces a missing or non-numeric price with a dash", () => {
    expect(price({ ...prices, oldPriceCents: null }, "fr")).toBe("— → 95,00 $");
    expect(price({ ...prices, newPriceCents: null }, "fr")).toBe("85,00 $ → —");
    expect(price({ oldPriceCents: 8500 }, "en")).toBe("$85.00 → —");
    expect(price({ ...prices, oldPriceCents: "abc" }, "en")).toBe("— → $95.00");
  });
});

describe("formatAuditDetails, other actions", () => {
  it("summarizes an invitation", () => {
    const metadata = { email: "lea@example.com", role: "STAFF" };
    expect(details("STAFF_INVITED", metadata, "fr")).toBe(
      "lea@example.com · Équipe",
    );
    expect(details("STAFF_INVITED", metadata, "en")).toBe(
      "lea@example.com · Staff",
    );
  });

  it("summarizes a cancelled slot, with its date in Toronto", () => {
    const metadata = {
      status: "OPEN",
      startsAt: "2027-01-15T14:30:00Z",
      practitionerName: "Dre Roy",
      serviceName: "Examen",
    };
    expect(details("SLOT_CANCELLED", metadata, "fr")).toMatch(
      /^Examen · Dre Roy · vendredi 15 janvier 2027.* 9 h 30 HNE · Libre$/,
    );
    expect(details("SLOT_CANCELLED", metadata, "en")).toMatch(
      /^Examen · Dre Roy · Friday,? January 15, 2027.* 9:30.* EST · Open$/,
    );
  });

  it.each(["status", "previousStatus"])(
    "tells a claimed slot from a claimed waitlist entry in %s",
    (key) => {
      const metadata = { [key]: "CLAIMED" };
      const slot = (lang: "fr" | "en") =>
        details("SLOT_CANCELLED", metadata, lang, "SLOT");
      const entry = (lang: "fr" | "en") =>
        details("WAITLIST_ENTRY_DELETED", metadata, lang, "WAITLIST_ENTRY");
      expect(slot("fr")).toBe("Repris");
      expect(slot("en")).toBe("Claimed");
      expect(entry("fr")).toBe("Créneau obtenu");
      expect(entry("en")).toBe("Got a slot");
    },
  );

  it("keeps the other statuses of a waitlist entry", () => {
    const status = (value: string) =>
      details(
        "WAITLIST_ENTRY_DELETED",
        { previousStatus: value },
        "fr",
        "WAITLIST_ENTRY",
      );
    expect(status("NOTIFIED")).toBe("Prévenu");
    expect(status("constructor")).toBe("constructor");
  });

  it("does not repeat a value", () => {
    const email = "lea@example.com";
    expect(details("STAFF_INVITED", { email, invitedEmail: email }, "fr")).toBe(
      email,
    );
  });

  it("shows a dash when there is nothing to say", () => {
    for (const metadata of [null, {}, { email: " " }, { internalId: 4 }]) {
      expect(details("SLOT_DELETED", metadata, "fr")).toBe("—");
    }
  });
});

describe("formatAuditDetails, metadata written by the backend", () => {
  it.each<
    [AuditAction, AuditLogItem["metadata"], fr: string, en: string]
  >([
    ["SLOT_CANCELLED", { offersCreated: 0 }, "0 offre envoyée", "0 offers sent"],
    ["SLOT_CANCELLED", { offersCreated: 1 }, "1 offre envoyée", "1 offer sent"],
    ["SLOT_CANCELLED", { offersCreated: 3 }, "3 offres envoyées", "3 offers sent"],
    [
      "STAFF_INVITED",
      { invitedEmail: "lea@example.com", role: "STAFF" },
      "lea@example.com · Équipe",
      "lea@example.com · Staff",
    ],
    [
      "STAFF_INVITATION_REVOKED",
      { invitedEmail: "lea@example.com" },
      "lea@example.com",
      "lea@example.com",
    ],
    ["STAFF_INVITATION_ACCEPTED", {}, "—", "—"],
    [
      "STAFF_REMOVED",
      { removedEmail: "lea@example.com", removedRole: "STAFF" },
      "lea@example.com · Équipe",
      "lea@example.com · Staff",
    ],
    [
      "SERVICE_CREATED",
      { serviceName: "Massage", durationMinutes: 60, priceCents: 8500 },
      "Massage · 60 min · 85,00 $",
      "Massage · 60 min · $85.00",
    ],
    [
      "SERVICE_CREATED",
      { serviceName: "Massage", durationMinutes: 60, priceCents: null },
      "Massage · 60 min",
      "Massage · 60 min",
    ],
    [
      "SERVICE_UPDATED",
      {
        serviceName: "Massage 60 min",
        oldDurationMinutes: 60,
        newDurationMinutes: 75,
      },
      "Massage 60 min · 60 min → 75 min",
      "Massage 60 min · 60 min → 75 min",
    ],
    [
      "SERVICE_UPDATED",
      {
        oldName: "Massage",
        newName: "Massage long",
        oldDurationMinutes: 60,
        newDurationMinutes: 75,
        oldPriceCents: 8500,
        newPriceCents: 9550,
        serviceName: "Massage long",
      },
      "Massage → Massage long · 60 min → 75 min · 85,00 $ → 95,50 $",
      "Massage → Massage long · 60 min → 75 min · $85.00 → $95.50",
    ],
    [
      "SERVICE_UPDATED",
      { oldPriceCents: null, newPriceCents: 9500, serviceName: "Massage" },
      "Massage · — → 95,00 $",
      "Massage · — → $95.00",
    ],
    [
      "SERVICE_UPDATED",
      { oldPriceCents: 9500, serviceName: "Massage" },
      "Massage · 95,00 $ → —",
      "Massage · $95.00 → —",
    ],
    [
      "WAITLIST_ENTRY_DELETED",
      { serviceId: 4, previousStatus: "NOTIFIED" },
      "Service n° 4 · Prévenu",
      "Service #4 · Notified",
    ],
    [
      "WAITLIST_CONSENT_RECORDED",
      {
        serviceId: 4,
        consentSource: "CLINIC_ATTESTED",
        consentTextVersion: "2026-12-31.v1",
        channels: ["EMAIL", "SMS"],
      },
      "Service n° 4",
      "Service #4",
    ],
    [
      "WAITLIST_CONSENT_ATTESTED",
      {
        channel: "SMS",
        consentSource: "CLINIC_ATTESTED",
        consentTextVersion: "2026-12-31.v1",
      },
      "Canal : SMS",
      "Channel: SMS",
    ],
    [
      "WAITLIST_SMS_OPTED_OUT",
      { source: "TWILIO_WEBHOOK", channel: "SMS" },
      "Réponse par SMS · Canal : SMS",
      "Text message reply · Channel: SMS",
    ],
    [
      "WAITLIST_SMS_OPTED_IN",
      { source: "TWILIO_WEBHOOK", channel: "SMS" },
      "Réponse par SMS · Canal : SMS",
      "Text message reply · Channel: SMS",
    ],
    [
      "WAITLIST_SMS_CARRIER_OPT_OUT_21610",
      { source: "TWILIO_21610", channel: "SMS" },
      "Envoi refusé par Twilio (erreur 21610) · Canal : SMS",
      "Message refused by Twilio (error 21610) · Channel: SMS",
    ],
    [
      "WAITLIST_EMAIL_UNSUBSCRIBED",
      { source: "PUBLIC_UNSUBSCRIBE", channel: "EMAIL" },
      "Lien de désinscription · Canal : Courriel",
      "Unsubscribe link · Channel: Email",
    ],
    // Unknown values are shown as sent.
    [
      "WAITLIST_SMS_OPTED_OUT",
      { source: "OTHER", channel: "constructor" },
      "OTHER · Canal : constructor",
      "OTHER · Channel: constructor",
    ],
    [
      "CLINIC_CONTACT_UPDATED",
      { addressSet: true, phoneSet: false, fieldsChanged: ["phone"] },
      "—",
      "—",
    ],
    // Never sent by the backend, and never shown if it were.
    [
      "CLINIC_CONTACT_UPDATED",
      { address: "12, rue Masson", phone: "514-555-0123" },
      "—",
      "—",
    ],
  ])("summarizes %s %j", (action, metadata, fr, en) => {
    expect(details(action, metadata, "fr")).toBe(fr);
    expect(details(action, metadata, "en")).toBe(en);
  });

  const slot = { serviceId: 4, startsAt: "2027-01-15T14:30:00Z" };

  it("summarizes a created slot", () => {
    const metadata = { ...slot, practitionerName: "Dre Roy" };
    expect(details("SLOT_CREATED", metadata, "fr")).toMatch(
      /^Service n° 4 · Dre Roy · vendredi 15 janvier 2027.* 9 h 30 HNE$/,
    );
    expect(details("SLOT_CREATED", metadata, "en")).toMatch(
      /^Service #4 · Dre Roy · Friday,? January 15, 2027.* 9:30.* EST$/,
    );
  });

  it("names the source of an imported slot", () => {
    const metadata = { ...slot, source: "ICS_IMPORT" };
    expect(details("SLOT_CREATED", metadata, "fr")).toMatch(
      /^Import \.ics · Service n° 4 · vendredi 15 janvier 2027/,
    );
    expect(details("SLOT_CREATED", metadata, "en")).toMatch(
      /^\.ics import · Service #4 · Friday,? January 15, 2027/,
    );
    expect(details("SLOT_CREATED", { source: "API" }, "fr")).toBe("API");
  });
});

describe("labels", () => {
  it("offers the entity types of the backend as filters", () => {
    expect([...AUDIT_ENTITY_TYPES].sort()).toEqual([
      "CLINIC",
      "SERVICE",
      "SLOT",
      "STAFF_INVITATION",
      "USER",
      "WAITLIST_ENTRY",
    ]);
  });

  const LABELS: Record<AuditAction, [fr: string, en: string]> = {
    SLOT_CREATED: ["Créneau créé", "Slot created"],
    SLOT_UPDATED: ["Créneau modifié", "Slot updated"],
    SLOT_DELETED: ["Créneau supprimé", "Slot deleted"],
    SLOT_CANCELLED: ["Créneau annulé", "Slot cancelled"],
    STAFF_INVITED: ["Membre invité", "Member invited"],
    STAFF_INVITATION_REVOKED: ["Invitation révoquée", "Invitation revoked"],
    STAFF_INVITATION_ACCEPTED: ["Invitation acceptée", "Invitation accepted"],
    STAFF_REMOVED: ["Membre retiré", "Member removed"],
    SERVICE_CREATED: ["Service créé", "Service created"],
    SERVICE_UPDATED: ["Service modifié", "Service updated"],
    SERVICE_PRICE_CHANGED: ["Prix modifié", "Price changed"],
    SERVICE_DELETED: ["Service supprimé", "Service deleted"],
    WAITLIST_ENTRY_DELETED: ["Inscription supprimée", "Waitlist entry deleted"],
    WAITLIST_CONSENT_RECORDED: [
      "Consentement enregistré à l'ajout",
      "Consent recorded when added",
    ],
    WAITLIST_CONSENT_ATTESTED: [
      "Consentement confirmé par l'établissement",
      "Consent confirmed by the business",
    ],
    WAITLIST_SMS_OPTED_OUT: [
      "Désinscription des SMS (STOP)",
      "Unsubscribed from SMS (STOP)",
    ],
    WAITLIST_SMS_OPTED_IN: [
      "Désinscription des SMS annulée (START)",
      "SMS opt-out cancelled (START)",
    ],
    WAITLIST_SMS_CARRIER_OPT_OUT_21610: [
      "SMS bloqués par l'opérateur (21610)",
      "SMS blocked by the carrier (21610)",
    ],
    WAITLIST_EMAIL_UNSUBSCRIBED: [
      "Désinscription des courriels",
      "Unsubscribed from emails",
    ],
    CLINIC_CONTACT_UPDATED: [
      "Coordonnées de l'établissement modifiées",
      "Business contact details updated",
    ],
  };

  const NOT_EMITTED = ["SLOT_UPDATED", "SLOT_DELETED", "SERVICE_DELETED"];

  it("offers the 17 actions of the backend as filters", () => {
    expect(AUDIT_ACTIONS).toHaveLength(17);
    expect([...AUDIT_ACTIONS].sort()).toEqual(
      Object.keys(LABELS)
        .filter((action) => !NOT_EMITTED.includes(action))
        .sort(),
    );
  });

  it("keeps the tone of the actions that are not filters", () => {
    expect(NOT_EMITTED.map(auditActionTone)).toEqual([
      "neutral",
      "danger",
      "danger",
    ]);
  });

  it.each(Object.entries(LABELS))("translates %s", (action, [fr, en]) => {
    expect(auditActionLabel(action, "fr")).toBe(fr);
    expect(auditActionLabel(action, "en")).toBe(en);
  });

  it("gives a contact update the tone of the other updates", () => {
    expect(auditActionTone("CLINIC_CONTACT_UPDATED")).toBe(
      auditActionTone("SERVICE_UPDATED"),
    );
  });

  it("gives a consent the tone of a success", () => {
    expect(auditActionTone("WAITLIST_CONSENT_RECORDED")).toBe("success");
    expect(auditActionTone("WAITLIST_CONSENT_ATTESTED")).toBe("success");
  });

  it("tells an opt-out from its cancellation, which gives no consent", () => {
    expect(auditActionTone("WAITLIST_SMS_OPTED_OUT")).toBe("danger");
    expect(auditActionTone("WAITLIST_SMS_CARRIER_OPT_OUT_21610")).toBe("danger");
    expect(auditActionTone("WAITLIST_EMAIL_UNSUBSCRIBED")).toBe("danger");
    expect(auditActionTone("WAITLIST_SMS_OPTED_IN")).toBe("neutral");
  });

  it("shows an unknown action as is, in a muted tone", () => {
    for (const action of ["CLINIC_RENAMED", "constructor"]) {
      expect(auditActionLabel(action, "fr")).toBe(action);
      expect(auditActionTone(action)).toBe("muted");
    }
  });

  it("names the entity, with its id if any", () => {
    const slot = { entityType: "SLOT", entityId: 12 };
    expect(formatAuditEntity(slot, "fr")).toBe("Créneau #12");
    expect(formatAuditEntity({ ...slot, entityId: null }, "en")).toBe("Slot");
    const clinic = { ...slot, entityType: "CLINIC" };
    expect(formatAuditEntity(clinic, "fr")).toBe("Établissement #12");
    expect(formatAuditEntity(clinic, "en")).toBe("Business #12");
    expect(formatAuditEntity({ ...slot, entityType: "INVOICE" }, "fr")).toBe(
      "INVOICE #12",
    );
  });
});

describe("auditActorLabel", () => {
  it.each<[AuditAction, AuditLogItem["metadata"], fr: string, en: string]>([
    [
      "WAITLIST_SMS_OPTED_OUT",
      { source: "TWILIO_WEBHOOK" },
      "Patient (STOP)",
      "Patient (STOP)",
    ],
    [
      "WAITLIST_SMS_OPTED_IN",
      { source: "TWILIO_WEBHOOK" },
      "Patient (START)",
      "Patient (START)",
    ],
    [
      "WAITLIST_SMS_CARRIER_OPT_OUT_21610",
      { source: "TWILIO_21610" },
      "Opérateur (21610)",
      "Carrier (21610)",
    ],
    [
      "WAITLIST_EMAIL_UNSUBSCRIBED",
      { source: "PUBLIC_UNSUBSCRIBE" },
      "Patient (lien de désinscription)",
      "Patient (unsubscribe link)",
    ],
    ["SLOT_CREATED", { source: "TWILIO_WEBHOOK" }, "Système", "System"],
    ["SLOT_CREATED", { source: "ICS_IMPORT" }, "Système", "System"],
    ["WAITLIST_SMS_OPTED_OUT", null, "Système", "System"],
  ])("names who did %s %j without an account", (action, metadata, fr, en) => {
    const item = { action, metadata, actorEmail: null };
    expect(auditActorLabel(item, "fr")).toBe(fr);
    expect(auditActorLabel(item, "en")).toBe(en);
  });

  it("prefers the account", () => {
    const item = {
      action: "SLOT_CREATED",
      metadata: { source: "TWILIO_21610" },
      actorEmail: "owner@example.com",
    };
    expect(auditActorLabel(item, "fr")).toBe("owner@example.com");
  });
});

describe("date range", () => {
  it("covers the whole day in Toronto", () => {
    expect(torontoDayStartUtc("2026-12-26")).toBe("2026-12-26T05:00:00.000Z");
    expect(torontoDayEndUtc("2026-12-26")).toBe("2026-12-27T04:59:59.999Z");
    expect(torontoDayEndUtc("2026-12-31")).toBe("2027-01-01T04:59:59.999Z");
  });

  it("follows the clock changes", () => {
    // 23 hours in March, 25 in November.
    expect(torontoDayStartUtc("2026-03-08")).toBe("2026-03-08T05:00:00.000Z");
    expect(torontoDayEndUtc("2026-03-08")).toBe("2026-03-09T03:59:59.999Z");
    expect(torontoDayStartUtc("2026-11-01")).toBe("2026-11-01T04:00:00.000Z");
    expect(torontoDayEndUtc("2026-11-01")).toBe("2026-11-02T04:59:59.999Z");
  });

  it("ignores a blank, partial or impossible date", () => {
    for (const date of ["", "0002-12-26", "2026-02-31"]) {
      expect(torontoDayStartUtc(date)).toBeNull();
      expect(torontoDayEndUtc(date)).toBeNull();
    }
  });
});

describe("buildAuditLogQuery", () => {
  it("only sends page and size without filters", () => {
    const params = toAuditLogParams(NO_AUDIT_FILTERS, 0);
    expect(buildAuditLogQuery(params)).toBe("page=0&size=25");
    expect(buildAuditLogQuery({ action: "", from: undefined })).toBe(
      "page=0&size=25",
    );
  });

  it("sends the filters in use", () => {
    const params = toAuditLogParams(
      {
        action: "SLOT_CREATED",
        entityType: "",
        from: "2026-12-26",
        to: "2026-12-26",
      },
      2,
    );
    expect(Object.fromEntries(new URLSearchParams(buildAuditLogQuery(params)))).toEqual({
      action: "SLOT_CREATED",
      from: "2026-12-26T05:00:00.000Z",
      to: "2026-12-27T04:59:59.999Z",
      page: "2",
      size: "25",
    });
  });
});
