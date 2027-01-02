"use client";

import { useEffect, useRef, useState } from "react";
import { useLanguage } from "@/i18n/LanguageProvider";
import {
  ApiError,
  attestWaitlistConsent,
  cancelWaitlistEntry,
  channelConsent,
  createWaitlistEntry,
  rejectedContact,
} from "@/lib/api";
import { isPatientEmail, normalizePhone } from "@/lib/validation";
import type {
  ChannelConsentStatus,
  ConsentChannel,
  CreateWaitlistEntryRequest,
  NotifyChannel,
  WaitlistEntryDto,
  WaitlistStatus,
} from "@/types/api";
import {
  CheckboxField,
  FormAlert,
  FormStatus,
  SelectField,
  TextField,
} from "../fields";
import { primaryButton } from "../styles";
import { ConfirmAction } from "./ConfirmAction";
import {
  Badge,
  CHANNEL_BADGES,
  CHANNELS,
  emptyList,
  fill,
  listItem,
  PanelLayout,
  ServiceSelect,
  useAddForm,
  useServiceName,
  type BadgeTone,
  type FieldErrors,
  type MessageKey,
  type PanelProps,
  type Parsed,
} from "./shared";

type Field =
  | "patientName"
  | "notifyChannel"
  | "patientEmail"
  | "emailConsent"
  | "patientPhone"
  | "smsConsent"
  | "serviceId";

/** Value of a checked box: the form only holds text. */
const CHECKED = "true";

const INITIAL: Record<Field, string> = {
  patientName: "",
  notifyChannel: "EMAIL",
  patientEmail: "",
  emailConsent: "",
  patientPhone: "",
  smsConsent: "",
  serviceId: "",
};

const STATUSES: Record<WaitlistStatus, { label: MessageKey; tone: BadgeTone }> =
  {
    WAITING: { label: "waitlistWaiting", tone: "neutral" },
    NOTIFIED: { label: "waitlistNotified", tone: "warning" },
    CLAIMED: { label: "waitlistClaimed", tone: "success" },
    CANCELLED: { label: "waitlistCancelled", tone: "muted" },
  };

interface ConsentBadge {
  labels: Record<ConsentChannel, MessageKey>;
  tone: BadgeTone;
  /** The labels already name their channel. */
  namesChannel?: true;
}

/** Neither allowed nor missing: there is nothing to confirm. */
const UNKNOWN_CONSENT: ConsentBadge = {
  labels: { SMS: "consentUnknown", EMAIL: "consentUnknown" },
  tone: "muted",
};

const CONSENTS: Record<
  Exclude<ChannelConsentStatus, "NOT_PROVIDED">,
  ConsentBadge
> = {
  OK: {
    labels: { SMS: "consentOkSms", EMAIL: "consentOkEmail" },
    tone: "success",
    namesChannel: true,
  },
  NO_CONSENT: {
    labels: { SMS: "consentMissing", EMAIL: "consentMissing" },
    tone: "warning",
  },
  OPTED_OUT: {
    labels: { SMS: "consentOptedOutSms", EMAIL: "consentOptedOutEmail" },
    tone: "danger",
  },
  // May come from another clinic: nothing more is said, and nothing can be done.
  UNAVAILABLE: {
    labels: { SMS: "consentUnavailableSms", EMAIL: "consentUnavailableEmail" },
    tone: "muted",
    namesChannel: true,
  },
};

const ATTESTATIONS: Record<ConsentChannel, MessageKey> = {
  SMS: "attestSms",
  EMAIL: "attestEmail",
};

/** The contact on file, that the API refuses to confirm. */
const INVALID_CONTACTS: Record<ConsentChannel, MessageKey> = {
  SMS: "attestInvalidPhone",
  EMAIL: "attestInvalidEmail",
};

/** Field of the form for a contact that the API refused. */
const REJECTED_CONTACTS: Record<ConsentChannel, FieldErrors<Field>> = {
  SMS: { patientPhone: "phoneRejected" },
  EMAIL: { patientEmail: "emailRejected" },
};

/** Why a consent cannot be confirmed, by code of the 409. */
function toConflictKey(code: ApiError["code"]): MessageKey {
  switch (code) {
    case "CHANNEL_OPTED_OUT":
      return "attestOptedOut";
    case "CHANNEL_UNAVAILABLE":
      return "attestUnavailable";
    case "CONTACT_NOT_PROVIDED":
      return "attestNoContact";
    case "WAITLIST_ENTRY_INELIGIBLE":
      return "attestInactive";
    default:
      return "attestConflict";
  }
}

function parse(
  values: Record<Field, string>,
): Parsed<Field, CreateWaitlistEntryRequest> {
  const errors: FieldErrors<Field> = {};
  const notifyChannel = values.notifyChannel as NotifyChannel;
  const patientName = values.patientName.trim();
  const email = values.patientEmail.trim();
  const phone = values.patientPhone.trim();
  const normalizedPhone = normalizePhone(phone);

  if (!patientName) errors.patientName = "required";
  if (!email) {
    if (notifyChannel !== "SMS") errors.patientEmail = "required";
  } else if (!isPatientEmail(email)) errors.patientEmail = "emailInvalid";
  if (email && !values.emailConsent) errors.emailConsent = "attestRequired";
  if (!phone) {
    if (notifyChannel !== "EMAIL") errors.patientPhone = "required";
  } else if (!normalizedPhone) errors.patientPhone = "phoneInvalid";
  if (phone && !values.smsConsent) errors.smsConsent = "attestRequired";
  if (!values.serviceId) errors.serviceId = "required";

  if (Object.keys(errors).length > 0) return { errors };
  const body: CreateWaitlistEntryRequest = {
    serviceId: Number(values.serviceId),
    patientName,
    notifyChannel,
    ...(email && { patientEmail: email, emailConsentAttested: true }),
    ...(normalizedPhone && {
      patientPhone: normalizedPhone,
      smsConsentAttested: true,
    }),
  };
  return { body };
}

const isActive = (status: WaitlistStatus) =>
  status === "WAITING" || status === "NOTIFIED";

/** Outcome of the last action on an entry: a removal or a consent. */
interface Outcome {
  /** Gardé ici car l'entrée peut disparaître à la relecture. */
  name: string;
  /** Null for a removal. */
  consentChannel: ConsentChannel | null;
  /** Null en cas de succès. */
  error: MessageKey | null;
}

/** Nœud qui affiche l'issue de l'action, et reçoit le focus. */
const outcomeId = (entryId: number) => `waitlist-outcome-${entryId}`;

interface WaitlistPanelProps extends PanelProps {
  entries: WaitlistEntryDto[];
  onSaved: (entry: WaitlistEntryDto) => void;
  /** Relit les listes, dont le statut a changé côté serveur. */
  onRefresh: () => void;
}

export function WaitlistPanel({
  entries,
  onRefresh,
  ...props
}: WaitlistPanelProps) {
  const { session, onError, onSaved } = props;
  const { t } = useLanguage();
  const d = t.dashboard;
  const serviceName = useServiceName(props.services);
  /** Par entrée : plusieurs actions peuvent se chevaucher. */
  const [outcomes, setOutcomes] = useState<Record<number, Outcome>>({});
  const orphansRef = useRef<HTMLDivElement>(null);
  /** Entrée dont le résultat a reçu le focus en dernier. */
  const focusedIdRef = useRef<number | null>(null);

  // Résultats dont l'entrée n'est plus dans la liste, par exemple après un 404.
  const orphans = Object.entries(outcomes).filter(
    ([id]) => !entries.some((entry) => entry.id === Number(id)),
  );

  // Who is still in the queue comes first. Someone just removed stays in place,
  // with the result of the action, until the page is left.
  const isCurrent = ({ id, status }: WaitlistEntryDto) =>
    isActive(status) || outcomes[id] !== undefined;
  const current = entries.filter(isCurrent);
  const finished = entries.filter((entry) => !isCurrent(entry));

  // Si l'entrée qui portait le focus disparaît, le focus suit son résultat.
  useEffect(() => {
    const id = focusedIdRef.current;
    if (id === null || entries.some((entry) => entry.id === id)) return;
    focusedIdRef.current = null;
    if (document.activeElement === document.body) orphansRef.current?.focus();
  }, [entries]);

  function toRemoveError(error: unknown): MessageKey {
    const message = onError(error);
    if (error instanceof ApiError) {
      if (error.status === 404 || error.status === 409) {
        onRefresh();
        return error.status === 404 ? "removeNotFound" : "removeConflict";
      }
    }
    if (message === "errorBusyUncertain") return "patientBusy";
    return message === "errorUncertain" ? "removeUncertain" : message;
  }

  function toAttestError(
    error: unknown,
    entry: WaitlistEntryDto,
    channel: ConsentChannel,
  ): MessageKey {
    const message = onError(error);
    if (error instanceof ApiError) {
      if (error.status === 409 && error.code === "CHANNEL_UNAVAILABLE") {
        // Stop offering the attestation even before, or without, the new list.
        onSaved({
          ...entry,
          ...(channel === "SMS"
            ? { smsStatus: "UNAVAILABLE" as const }
            : { emailStatus: "UNAVAILABLE" as const }),
        });
      }
      if (error.status === 404 || error.status === 409) {
        onRefresh();
        return error.status === 404
          ? "removeNotFound"
          : toConflictKey(error.code);
      }
      if (error.code === "INVALID_CONTACT") return INVALID_CONTACTS[channel];
    }
    if (message === "errorBusyUncertain") return "patientBusy";
    if (message === "errorUncertain") return "attestUncertain";
    // There is no field to check here.
    return message === "errorInvalid" ? "errorGeneric" : message;
  }

  /** Runs an action on an entry, then shows its outcome next to it. */
  async function act(
    entry: WaitlistEntryDto,
    consentChannel: ConsentChannel | null,
    send: () => Promise<WaitlistEntryDto>,
    toError: (error: unknown) => MessageKey,
  ) {
    const settle = (error: MessageKey | null) =>
      setOutcomes((current) => ({
        ...current,
        [entry.id]: { name: entry.patientName, consentChannel, error },
      }));

    setOutcomes((current) => {
      const next = { ...current };
      delete next[entry.id];
      return next;
    });
    try {
      onSaved(await send());
      settle(null);
    } catch (error) {
      settle(toError(error));
    }
    focusOutcome(entry.id);
  }

  const remove = (entry: WaitlistEntryDto) =>
    act(
      entry,
      null,
      () => cancelWaitlistEntry(session.clinicId, entry.id),
      toRemoveError,
    );

  const attest = (entry: WaitlistEntryDto, channel: ConsentChannel) =>
    act(
      entry,
      channel,
      () => attestWaitlistConsent(session.clinicId, entry.id, channel),
      (error) => toAttestError(error, entry, channel),
    );

  /**
   * Le bouton utilisé peut disparaître : le focus va au résultat, sauf si
   * l'utilisateur est déjà passé à autre chose, comme un autre retrait.
   */
  function focusOutcome(entryId: number) {
    const result = document.getElementById(outcomeId(entryId));
    const active = document.activeElement;
    if (
      active &&
      active !== document.body &&
      !result?.closest("li")?.contains(active)
    ) {
      return;
    }
    focusedIdRef.current = entryId;
    (result ?? orphansRef.current)?.focus();
  }

  /** No action on a channel the patient opted out of: only they can return. */
  function renderConsent(entry: WaitlistEntryDto, channel: ConsentChannel) {
    const consent = channelConsent(entry, channel);
    if (consent === "NOT_PROVIDED") return null;
    const { labels, tone, namesChannel } = consent
      ? CONSENTS[consent]
      : UNKNOWN_CONSENT;
    const channelName = d[CHANNEL_BADGES[channel]];
    const label = d[labels[channel]];
    // STOP applies to every clinic, unlike an email unsubscribe.
    const scopeId =
      channel === "SMS" && consent === "OPTED_OUT"
        ? `waitlist-sms-scope-${entry.id}`
        : undefined;
    return (
      <li key={channel} className="max-w-full min-w-0">
        <div className="flex">
          <Badge
            tone={tone}
            describedBy={scopeId}
            label={
              namesChannel
                ? label
                : fill(d.consentStatus, { channel: channelName, status: label })
            }
          />
        </div>
        {scopeId && (
          <p id={scopeId} className="mt-1 text-xs text-stone-600">
            {d.smsOptOutScope}
          </p>
        )}
        {consent === "NO_CONSENT" && isActive(entry.status) && (
          <ConfirmAction
            attestation
            label={d.attestAction}
            target={`${channelName}, ${entry.patientName}`}
            question={fill(d[ATTESTATIONS[channel]], {
              clinic: session.clinicName,
            })}
            confirmLabel={d.attestAction}
            pendingLabel={d.attesting}
            onConfirm={() => attest(entry, channel)}
          />
        )}
      </li>
    );
  }

  function renderEntry(entry: WaitlistEntryDto) {
    const status = STATUSES[entry.status];
    const outcome = outcomes[entry.id];
    const consents = (["EMAIL", "SMS"] as const)
      .map((channel) => renderConsent(entry, channel))
      .filter(Boolean);
    return (
      <li key={entry.id} className={listItem}>
        <div className="flex items-start justify-between gap-3">
          {entry.patientName ? (
            <p className="min-w-0 font-semibold break-words">
              {entry.patientName}
            </p>
          ) : (
            <p className="min-w-0 text-stone-600 break-words">
              {d.removedPerson}
            </p>
          )}
          <Badge tone={status.tone} label={d[status.label]} />
        </div>
        <p className="mt-1 break-words text-stone-700">
          {serviceName(entry.serviceId)}
        </p>
        {entry.patientEmail && (
          <p className="mt-2 text-sm break-all text-stone-700">
            {entry.patientEmail}
          </p>
        )}
        {entry.patientPhone && (
          <p className="mt-1 text-sm text-stone-700 tabular-nums">
            {entry.patientPhone}
          </p>
        )}
        {entry.smsStatus === "NOT_PROVIDED" &&
        entry.emailStatus === "NOT_PROVIDED" &&
        entry.patientEmail === null &&
        entry.patientPhone === null ? null : (
          <p className="mt-1 text-sm text-stone-600">
            {fill(d.channelSummary, {
              channel: d[CHANNELS[entry.notifyChannel]],
            })}
          </p>
        )}
        {consents.length > 0 && (
          <ul
            aria-label={d.consentList}
            className="mt-3 flex flex-wrap items-start gap-2"
          >
            {consents}
          </ul>
        )}
        {isActive(entry.status) && (
          <ConfirmAction
            label={d.removeEntry}
            target={entry.patientName}
            question={fill(d.removeQuestion, {
              name: entry.patientName,
            })}
            confirmLabel={d.removeConfirm}
            pendingLabel={d.removing}
            onConfirm={() => remove(entry)}
          />
        )}
        <div
          id={outcomeId(entry.id)}
          tabIndex={-1}
          className={`outline-none ${outcome ? "mt-3" : ""}`}
        >
          <ActionResult outcome={outcome} />
        </div>
      </li>
    );
  }

  return (
    <PanelLayout
      title={d.waitlistPeople}
      formId="waitlist-form"
      formTitle={d.addEntry}
      form={<WaitlistForm {...props} />}
    >
      <div
        ref={orphansRef}
        tabIndex={-1}
        className={`outline-none ${orphans.length > 0 ? "mb-4 space-y-3" : ""}`}
      >
        {orphans.map(([id, outcome]) => (
          <ActionResult key={id} outcome={outcome} withName />
        ))}
      </div>

      {current.length === 0 ? (
        <div className={emptyList}>
          <p>{d.waitlistEmpty}</p>
          <p className="mt-1 text-sm">{d.waitlistEmptyHint}</p>
        </div>
      ) : (
        <ul className="space-y-3">{current.map(renderEntry)}</ul>
      )}

      {finished.length > 0 && (
        <details className="mt-5">
          <summary className="min-h-11 cursor-pointer rounded-lg py-2.5 font-semibold text-stone-700 hover:text-stone-950">
            {fill(d.waitlistFinished, { count: finished.length })}
          </summary>
          <ul className="mt-2 space-y-3">{finished.map(renderEntry)}</ul>
        </details>
      )}
    </PanelLayout>
  );
}

/** Rendu même sans résultat, pour que celui-ci soit annoncé à son arrivée. */
function ActionResult({
  outcome,
  withName = false,
}: {
  outcome: Outcome | undefined;
  /** Nomme le patient dans l'erreur, quand son entrée n'est plus à côté. */
  withName?: boolean;
}) {
  const { t } = useLanguage();
  const d = t.dashboard;
  const error = outcome?.error;
  const channel = outcome?.consentChannel;

  return (
    <>
      <FormStatus
        message={
          outcome &&
          !error &&
          (channel
            ? fill(d.attestDone, {
                channel: d[CHANNEL_BADGES[channel]],
                name: outcome.name,
              })
            : fill(d.removeDone, { name: outcome.name }))
        }
      />
      <FormAlert
        message={
          error && (
            <>
              {withName && <strong>{outcome.name} — </strong>}
              {d[error]}
            </>
          )
        }
      />
    </>
  );
}

function WaitlistForm({
  session,
  services,
  onError,
  onSaved,
}: Omit<WaitlistPanelProps, "entries" | "onRefresh">) {
  const { t } = useLanguage();
  const d = t.dashboard;
  const form = useAddForm({
    id: "waitlist",
    initial: INITIAL,
    parse,
    submit: async (body) =>
      onSaved(await createWaitlistEntry(session.clinicId, body)),
    onError,
    toFieldErrors: (error, body) => {
      const rejected = rejectedContact(error, body);
      return rejected && REJECTED_CONTACTS[rejected];
    },
  });
  const channel = form.values.notifyChannel;
  const emailRequired = channel !== "SMS";
  const phoneRequired = channel !== "EMAIL";
  const label = (text: string, required: boolean) =>
    required ? text : `${text} (${d.optional})`;

  /** A cleared contact also takes its attestation back. */
  function contactField(
    name: "patientEmail" | "patientPhone",
    consent: "emailConsent" | "smsConsent",
  ) {
    const field = form.field(name);
    return {
      ...field,
      onChange: (value: string) => {
        field.onChange(value);
        if (!value.trim()) form.field(consent).onChange("");
      },
    };
  }

  function attestation(
    name: "emailConsent" | "smsConsent",
    contact: "patientEmail" | "patientPhone",
    channel: ConsentChannel,
  ) {
    if (!form.values[contact].trim()) return null;
    const { value, onChange, ...field } = form.field(name);
    return (
      <CheckboxField
        {...field}
        label={fill(d[ATTESTATIONS[channel]], { clinic: session.clinicName })}
        checked={value === CHECKED}
        disabled={form.pending}
        onChange={(checked) => onChange(checked ? CHECKED : "")}
      />
    );
  }

  return (
    <form noValidate onSubmit={form.handleSubmit} className="space-y-5">
      <TextField
        {...form.field("patientName")}
        label={d.patientName}
        required
        readOnly={form.pending}
        maxLength={150}
        autoComplete="off"
      />
      <SelectField
        {...form.field("notifyChannel", ["patientEmail", "patientPhone"])}
        label={d.channel}
        required
        disabled={form.pending}
      >
        {(Object.keys(CHANNELS) as NotifyChannel[]).map((value) => (
          <option key={value} value={value}>
            {d[CHANNELS[value]]}
          </option>
        ))}
      </SelectField>
      <TextField
        {...contactField("patientEmail", "emailConsent")}
        label={label(d.email, emailRequired)}
        type="email"
        required={emailRequired}
        readOnly={form.pending}
        maxLength={255}
        autoComplete="off"
      />
      {attestation("emailConsent", "patientEmail", "EMAIL")}
      <TextField
        {...contactField("patientPhone", "smsConsent")}
        label={label(d.phone, phoneRequired)}
        type="tel"
        required={phoneRequired}
        readOnly={form.pending}
        maxLength={32}
        autoComplete="off"
      />
      {attestation("smsConsent", "patientPhone", "SMS")}
      <ServiceSelect
        {...form.field("serviceId")}
        services={services}
        required
        disabled={form.pending}
      />
      <FormAlert message={form.formError && d[form.formError]} />
      <button
        type="submit"
        disabled={form.pending}
        className={`${primaryButton} w-full`}
      >
        {form.pending ? d.addingEntry : d.addEntry}
      </button>
      <FormStatus message={form.succeeded && d.entryAdded} />
    </form>
  );
}
