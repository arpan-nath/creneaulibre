"use client";

import { useRef, useState, type ReactNode } from "react";
import { useLanguage } from "@/i18n/LanguageProvider";
import { ApiError, cancelSlot, createSlot } from "@/lib/api";
import {
  formatCompactRange,
  torontoLocalToUtc,
  type LocalTimeError,
} from "@/lib/datetime";
import type {
  CancelSlotResponse,
  CreateSlotRequest,
  SlotDto,
  SlotStatus,
} from "@/types/api";
import { FormAlert, FormStatus, TextField } from "../fields";
import { infoBox, primaryButton, secondaryButton } from "../styles";
import { ConfirmAction } from "./ConfirmAction";
import {
  Badge,
  emptyList,
  fill,
  listItem,
  PanelLayout,
  ServiceSelect,
  useAction,
  useAddForm,
  useServiceName,
  type BadgeTone,
  type FieldErrors,
  type MessageKey,
  type PanelProps,
  type Parsed,
} from "./shared";
import { SlotOffers } from "./SlotOffers";

type Filter = "ALL" | SlotStatus;
type Field = "serviceId" | "practitionerName" | "startsAt" | "endsAt";

const FILTERS: Record<Filter, MessageKey> = {
  ALL: "filterAll",
  BOOKED: "slotBooked",
  OPEN: "slotOpen",
  CLAIMED: "slotClaimed",
  EXPIRED: "slotExpired",
};

const TONES: Record<SlotStatus, BadgeTone> = {
  BOOKED: "neutral",
  OPEN: "warning",
  CLAIMED: "success",
  EXPIRED: "muted",
};

const INITIAL: Record<Field, string> = {
  serviceId: "",
  practitionerName: "",
  startsAt: "",
  endsAt: "",
};

const TIME_ERRORS: Record<LocalTimeError, MessageKey> = {
  invalid: "timeInvalid",
  nonexistent: "timeNonexistent",
  ambiguous: "timeAmbiguous",
};

function parse(
  values: Record<Field, string>,
): Parsed<Field, CreateSlotRequest> {
  const errors: FieldErrors<Field> = {};
  const practitionerName = values.practitionerName.trim();
  if (!values.serviceId) errors.serviceId = "required";
  if (!practitionerName) errors.practitionerName = "required";

  function toUtc(name: "startsAt" | "endsAt"): string {
    if (!values[name]) {
      errors[name] = "required";
      return "";
    }
    const result = torontoLocalToUtc(values[name]);
    if ("iso" in result) return result.iso;
    errors[name] = TIME_ERRORS[result.error];
    return "";
  }

  const startsAt = toUtc("startsAt");
  const endsAt = toUtc("endsAt");
  if (startsAt && endsAt && Date.parse(endsAt) <= Date.parse(startsAt)) {
    errors.endsAt = "endBeforeStart";
  }

  if (Object.keys(errors).length > 0) return { errors };
  const body: CreateSlotRequest = {
    serviceId: Number(values.serviceId),
    practitionerName,
    startsAt,
    endsAt,
  };
  return { body };
}

interface SlotsPanelProps extends PanelProps {
  slots: SlotDto[];
  /** Change quand les offres dépliées doivent être relues. */
  offersVersion: number;
  onSaved: (slot: SlotDto) => void;
  /** Relit les listes, dont le statut a changé côté serveur. */
  onRefresh: () => void;
}

export function SlotsPanel({
  session,
  services,
  slots,
  offersVersion,
  onError,
  onSaved,
  onRefresh,
}: SlotsPanelProps) {
  const { t, lang } = useLanguage();
  const d = t.dashboard;
  const serviceName = useServiceName(services);
  const [filter, setFilter] = useState<Filter>("ALL");
  const [cancelled, setCancelled] = useState<CancelSlotResponse | null>(null);
  const [cancelError, setCancelError] = useState<MessageKey | null>(null);
  const [expandedIds, setExpandedIds] = useState<readonly number[]>([]);
  const { pending, run } = useAction();
  const resultRef = useRef<HTMLDivElement>(null);

  const visible = slots
    .filter((slot) => filter === "ALL" || slot.status === filter)
    .sort((a, b) => Date.parse(a.startsAt) - Date.parse(b.startsAt));

  const describe = (slot: SlotDto) =>
    [
      serviceName(slot.serviceId),
      slot.practitionerName,
      formatCompactRange(slot.startsAt, slot.endsAt, lang),
    ].join(", ");

  function offersMessage(count: number): string {
    if (count === 0) return d.offersNone;
    return fill(count === 1 ? d.offersOne : d.offersMany, { count });
  }

  /** Le créneau doit rester visible, quel que soit le filtre. */
  function reveal(slot: SlotDto) {
    setFilter((current) => (current === slot.status ? current : "ALL"));
  }

  function toggleOffers(id: number) {
    setExpandedIds((current) =>
      current.includes(id)
        ? current.filter((expanded) => expanded !== id)
        : [...current, id],
    );
  }

  function cancel(slot: SlotDto) {
    return run(async () => {
      setCancelled(null);
      setCancelError(null);
      try {
        const result = await cancelSlot(session.clinicId, slot.id);
        onSaved(result.slot);
        setCancelled(result);
        reveal(result.slot);
        if (result.offersSent > 0) {
          setExpandedIds((current) =>
            current.includes(slot.id) ? current : [...current, slot.id],
          );
          // Les patients prévenus sont passés de WAITING à NOTIFIED. Relit
          // aussi les offres déjà dépliées.
          onRefresh();
        }
      } catch (error) {
        const message = onError(error);
        if (
          error instanceof ApiError &&
          (error.status === 404 || error.status === 409)
        ) {
          setCancelError("cancelConflict");
          onRefresh();
        } else {
          setCancelError(
            message === "errorUncertain" ? "cancelUncertain" : message,
          );
        }
      }
      // Le bouton utilisé peut disparaître : le focus va au résultat.
      resultRef.current?.focus();
    });
  }

  function handleCreated(slot: SlotDto) {
    onSaved(slot);
    reveal(slot);
  }

  return (
    <PanelLayout
      title={d.slotsTab}
      formId="slot-form"
      formTitle={d.addSlot}
      form={
        <SlotForm
          session={session}
          services={services}
          onError={onError}
          onSaved={handleCreated}
        />
      }
    >
      <div
        role="group"
        aria-label={d.filterLabel}
        className="mb-4 flex flex-wrap gap-2"
      >
        {(Object.keys(FILTERS) as Filter[]).map((value) => (
          <button
            key={value}
            type="button"
            aria-pressed={filter === value}
            onClick={() => setFilter(value)}
            className="min-h-11 min-w-11 rounded-full border border-stone-300 bg-white px-4 text-sm font-semibold text-stone-700 transition-colors hover:border-stone-400 hover:bg-stone-50 aria-pressed:border-teal-800 aria-pressed:bg-teal-800 aria-pressed:text-white"
          >
            {d[FILTERS[value]]}
          </button>
        ))}
      </div>

      <div
        ref={resultRef}
        tabIndex={-1}
        className={`outline-none ${cancelled || cancelError ? "mb-4" : ""}`}
      >
        <FormStatus
          message={
            cancelled && (
              <>
                {fill(d.cancelDone, { details: describe(cancelled.slot) })}{" "}
                <strong>{offersMessage(cancelled.offersSent)}</strong>
              </>
            )
          }
        />
        <FormAlert message={cancelError && d[cancelError]} />
      </div>

      {slots.length > 0 && (
        <p className={`${infoBox} mb-4`}>{d.cascadeNote}</p>
      )}

      {visible.length === 0 ? (
        <p className={emptyList}>
          {slots.length === 0 ? d.slotsEmpty : d.slotsEmptyFilter}
        </p>
      ) : (
        <ul className="space-y-3">
          {visible.map((slot) => (
            <li key={slot.id} className={listItem}>
              <div className="flex items-start justify-between gap-3">
                <div className="min-w-0">
                  <p className="text-sm font-semibold text-teal-900 tabular-nums">
                    {formatCompactRange(slot.startsAt, slot.endsAt, lang)}
                  </p>
                  <p className="mt-1 font-semibold break-words">
                    {serviceName(slot.serviceId)}
                  </p>
                </div>
                <Badge
                  tone={TONES[slot.status]}
                  label={d[FILTERS[slot.status]]}
                />
              </div>
              <p className="mt-0.5 break-words text-stone-700">
                {slot.practitionerName}
              </p>
              {slot.status === "BOOKED" ? (
                <ConfirmAction
                  label={d.cancelSlot}
                  target={describe(slot)}
                  question={d.cancelQuestion}
                  confirmLabel={d.cancelConfirm}
                  pendingLabel={d.cancelling}
                  disabled={pending}
                  onConfirm={() => cancel(slot)}
                />
              ) : (
                <OffersDisclosure
                  slotId={slot.id}
                  target={describe(slot)}
                  expanded={expandedIds.includes(slot.id)}
                  onToggle={() => toggleOffers(slot.id)}
                >
                  <SlotOffers
                    session={session}
                    slotId={slot.id}
                    version={offersVersion}
                    onError={onError}
                  />
                </OffersDisclosure>
              )}
            </li>
          ))}
        </ul>
      )}
    </PanelLayout>
  );
}

/** Les offres ne sont montées, donc chargées, qu'une fois dépliées. */
function OffersDisclosure({
  slotId,
  target,
  expanded,
  onToggle,
  children,
}: {
  slotId: number;
  target: string;
  expanded: boolean;
  onToggle: () => void;
  children: ReactNode;
}) {
  const { t } = useLanguage();
  const regionId = `slot-offers-${slotId}`;
  return (
    <>
      <button
        type="button"
        aria-expanded={expanded}
        aria-controls={regionId}
        aria-label={`${t.dashboard.offers}, ${target}`}
        onClick={onToggle}
        className={`${secondaryButton} mt-3 w-full gap-2 sm:w-auto`}
      >
        {t.dashboard.offers}
        <svg
          aria-hidden="true"
          viewBox="0 0 24 24"
          className={`size-4 ${expanded ? "rotate-180" : ""}`}
          fill="none"
          stroke="currentColor"
          strokeWidth="2.5"
          strokeLinecap="round"
          strokeLinejoin="round"
        >
          <path d="m6 9 6 6 6-6" />
        </svg>
      </button>
      <div id={regionId} hidden={!expanded}>
        {expanded && children}
      </div>
    </>
  );
}

function SlotForm({
  session,
  services,
  onError,
  onSaved,
}: PanelProps & { onSaved: (slot: SlotDto) => void }) {
  const { t } = useLanguage();
  const d = t.dashboard;
  const form = useAddForm({
    id: "slot",
    initial: INITIAL,
    parse,
    submit: async (body) =>
      onSaved(await createSlot(session.clinicId, body)),
    onError,
  });
  const timeField = {
    type: "datetime-local",
    required: true,
    readOnly: form.pending,
    max: "9999-12-31T23:59",
    describedBy: "slot-time-zone",
  };

  return (
    <form noValidate onSubmit={form.handleSubmit} className="space-y-5">
      <ServiceSelect
        {...form.field("serviceId")}
        services={services}
        required
        disabled={form.pending}
      />
      <TextField
        {...form.field("practitionerName")}
        label={d.practitioner}
        required
        readOnly={form.pending}
        maxLength={150}
        autoComplete="off"
      />
      <TextField
        {...form.field("startsAt", ["endsAt"])}
        {...timeField}
        label={d.startsAt}
      />
      <TextField {...form.field("endsAt")} {...timeField} label={d.endsAt} />
      <p id="slot-time-zone" className={infoBox}>
        {d.timeZoneHint}
      </p>
      <FormAlert message={form.formError && d[form.formError]} />
      <button
        type="submit"
        disabled={form.pending}
        className={`${primaryButton} w-full`}
      >
        {form.pending ? d.addingSlot : d.addSlot}
      </button>
      <FormStatus message={form.succeeded && d.slotAdded} />
    </form>
  );
}
