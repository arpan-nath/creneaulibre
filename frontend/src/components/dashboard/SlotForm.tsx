"use client";

import { useState } from "react";
import { useLanguage } from "@/i18n/LanguageProvider";
import { createSlot } from "@/lib/api";
import {
  addDays,
  addMinutesToLocal,
  torontoLocalToUtc,
  toTorontoLocal,
  type LocalTimeError,
} from "@/lib/datetime";
import type { CreateSlotRequest, SlotDto } from "@/types/api";
import { FormAlert, TextField } from "../fields";
import { infoBox, primaryButton } from "../styles";
import {
  fill,
  pill,
  ServiceSelect,
  useAddForm,
  type FieldErrors,
  type MessageKey,
  type PanelProps,
  type Parsed,
} from "./shared";

type Field = "serviceId" | "practitionerName" | "startsAt" | "endsAt";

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

const OPENING_HOUR = 9;

/**
 * Suggested start on this day: 9:00, or the next full hour if that has passed
 * today. Late in the evening, 9:00 the next day.
 */
function suggestStart(day: string, now: number): string {
  const local = toTorontoLocal(now);
  const nextHour = Number(local.slice(11, 13)) + 1;
  if (day !== local.slice(0, 10) || nextHour <= OPENING_HOUR) {
    return `${day}T09:00`;
  }
  return nextHour < 24
    ? `${day}T${String(nextHour).padStart(2, "0")}:00`
    : `${addDays(day, 1)}T09:00`;
}

interface SlotFormProps extends PanelProps {
  /** Day shown in the schedule, followed until a start is chosen. */
  day: string;
  /** When the form was opened, in ms. */
  openedAt: number;
  /** Names already used by the clinic. */
  practitioners: string[];
  onSaved: (slot: SlotDto) => void;
}

export function SlotForm({
  session,
  services,
  day,
  openedAt,
  practitioners,
  onError,
  onSaved,
}: SlotFormProps) {
  const { t } = useLanguage();
  const d = t.dashboard;
  const [startEdited, setStartEdited] = useState(false);
  /** The end was typed: it no longer follows the service and the start. */
  const [endEdited, setEndEdited] = useState(false);

  const durationOf = (serviceId: string) =>
    services.find(({ id }) => String(id) === serviceId)?.durationMinutes;

  const form = useAddForm({
    id: "slot",
    initial: INITIAL,
    parse,
    submit: async (body) =>
      onSaved(await createSlot(session.clinicId, body)),
    onError,
    derive: (typed) => {
      const startsAt = startEdited
        ? typed.startsAt
        : suggestStart(day, openedAt);
      const minutes = durationOf(typed.serviceId);
      const computed = minutes ? addMinutesToLocal(startsAt, minutes) : "";
      return {
        ...typed,
        startsAt,
        endsAt: endEdited ? typed.endsAt : computed,
      };
    },
  });

  const duration = durationOf(form.values.serviceId);
  const service = form.field("serviceId", ["endsAt"]);
  const practitioner = form.field("practitionerName");
  const start = form.field("startsAt", ["endsAt"]);
  const end = form.field("endsAt");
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
        {...service}
        onChange={(value) => {
          setEndEdited(false);
          service.onChange(value);
        }}
        services={services}
        required
        disabled={form.pending}
      />
      <div className="space-y-3">
        <TextField
          {...practitioner}
          label={d.practitioner}
          required
          readOnly={form.pending}
          maxLength={150}
          autoComplete="off"
        />
        {practitioners.length > 0 && (
          <div
            role="group"
            aria-label={d.practitionerPicks}
            className="flex flex-wrap gap-2"
          >
            {practitioners.map((name) => (
              <button
                key={name}
                type="button"
                disabled={form.pending}
                aria-pressed={practitioner.value.trim() === name}
                onClick={() => practitioner.onChange(name)}
                className={pill}
              >
                {name}
              </button>
            ))}
          </div>
        )}
      </div>
      <TextField
        {...start}
        {...timeField}
        onChange={(value) => {
          setStartEdited(true);
          setEndEdited(false);
          start.onChange(value);
        }}
        label={d.startsAt}
      />
      <TextField
        {...end}
        {...timeField}
        onChange={(value) => {
          // Clearing the end goes back to the computed one.
          setEndEdited(value !== "");
          end.onChange(value);
        }}
        label={d.endsAt}
        hint={
          !endEdited && end.value && duration
            ? fill(d.endComputed, { count: duration })
            : undefined
        }
      />
      <p id="slot-time-zone" className={infoBox}>
        {d.timeZoneHint}
      </p>
      <FormAlert message={form.formError && d[form.formError]} />
      <button
        type="submit"
        disabled={form.pending}
        className={`${primaryButton} w-full`}
      >
        {form.pending ? d.addingSlot : d.addSlotSubmit}
      </button>
    </form>
  );
}
