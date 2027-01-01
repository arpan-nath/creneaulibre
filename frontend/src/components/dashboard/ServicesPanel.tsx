"use client";

import { useRef, useState } from "react";
import { flushSync } from "react-dom";
import { useLanguage } from "@/i18n/LanguageProvider";
import { createService, updateService } from "@/lib/api";
import {
  centsToPriceInput,
  formatCadCents,
  parsePriceToCents,
} from "@/lib/currency";
import type { CreateServiceRequest, ServiceDto } from "@/types/api";
import { FormAlert, FormStatus, TextField } from "../fields";
import { primaryButton, secondaryButton } from "../styles";
import { ClinicContactCard } from "./ClinicContactCard";
import {
  emptyList,
  fill,
  listItem,
  PanelLayout,
  useAddForm,
  type FieldErrors,
  type PanelProps,
  type Parsed,
} from "./shared";

type Field = "name" | "durationMinutes" | "price";

const INITIAL: Record<Field, string> = {
  name: "",
  durationMinutes: "",
  price: "",
};

/** Highest price accepted by the API. */
const MAX_PRICE_CENTS = 10_000_000;

function parse(
  values: Record<Field, string>,
): Parsed<Field, CreateServiceRequest> {
  const errors: FieldErrors<Field> = {};
  const name = values.name.trim();
  const duration = values.durationMinutes.trim();
  const durationMinutes = /^\d+$/.test(duration) ? Number(duration) : 0;

  const priceCents = parsePriceToCents(values.price);

  if (!name) errors.name = "required";
  if (!duration) errors.durationMinutes = "required";
  else if (durationMinutes <= 0) errors.durationMinutes = "durationInvalid";
  if (priceCents === "invalid") errors.price = "priceInvalid";
  else if (priceCents !== null && priceCents > MAX_PRICE_CENTS) {
    errors.price = "priceTooHigh";
  }

  if (Object.keys(errors).length > 0) return { errors };
  const body: CreateServiceRequest = {
    name,
    durationMinutes,
    ...(typeof priceCents === "number" && { priceCents }),
  };
  return { body };
}

export function ServicesPanel({
  session,
  services,
  onError,
  onSaved,
}: PanelProps & { onSaved: (service: ServiceDto) => void }) {
  const { t } = useLanguage();
  const d = t.dashboard;

  return (
    <div className="space-y-6">
      <PanelLayout
        title={d.servicesOffered}
        formId="service-form"
        formTitle={d.addService}
        form={
          <ServiceForm session={session} onError={onError} onSaved={onSaved} />
        }
      >
        {services.length === 0 ? (
          <p className={emptyList}>{d.servicesEmpty}</p>
        ) : (
          <ul className="space-y-3">
            {services.map((service) => (
              <ServiceItem
                key={service.id}
                service={service}
                session={session}
                onError={onError}
                onSaved={onSaved}
              />
            ))}
          </ul>
        )}
      </PanelLayout>
      <ClinicContactCard session={session} onError={onError} />
    </div>
  );
}

type FormProps = Pick<PanelProps, "session" | "onError"> & {
  onSaved: (service: ServiceDto) => void;
};

/** A service, that can be edited in place. */
function ServiceItem({
  service,
  onSaved,
  ...props
}: FormProps & { service: ServiceDto }) {
  const { t, lang } = useLanguage();
  const d = t.dashboard;
  const [editing, setEditing] = useState(false);
  const [saved, setSaved] = useState(false);
  const itemRef = useRef<HTMLLIElement>(null);
  const editRef = useRef<HTMLButtonElement>(null);

  /** The focus follows what replaces the element just used. */
  function edit(next: boolean, done = false) {
    flushSync(() => {
      setEditing(next);
      setSaved(done);
    });
    if (next) itemRef.current?.querySelector("input")?.focus();
    else editRef.current?.focus();
  }

  return (
    <li ref={itemRef} className={listItem}>
      {editing ? (
        <ServiceForm
          {...props}
          service={service}
          onSaved={(updated) => {
            onSaved(updated);
            edit(false, true);
          }}
          onClose={() => edit(false)}
        />
      ) : (
        <div className="flex flex-wrap items-center gap-x-4 gap-y-3">
          <div className="min-w-0 flex-[1_1_9rem]">
            <p className="font-semibold break-words">{service.name}</p>
            <p className="mt-0.5 text-sm text-stone-600 tabular-nums">
              {fill(d.minutes, { count: service.durationMinutes })}
            </p>
          </div>
          {service.priceCents == null ? (
            <span className="text-sm text-stone-600">{d.priceNone}</span>
          ) : (
            <span className="rounded-full bg-teal-50 px-3 py-1 font-semibold text-teal-900 tabular-nums ring-1 ring-teal-800/20 ring-inset">
              {formatCadCents(service.priceCents, lang)}
            </span>
          )}
          <button
            ref={editRef}
            type="button"
            onClick={() => edit(true)}
            className={secondaryButton}
          >
            {d.serviceEdit}
            <span className="sr-only">, {service.name}</span>
          </button>
        </div>
      )}
      <div className={saved ? "mt-3" : undefined}>
        <FormStatus message={saved && d.serviceSaved} />
      </div>
    </li>
  );
}

/** Adds a service, or edits the one given. */
function ServiceForm({
  session,
  service,
  onError,
  onSaved,
  onClose,
}: FormProps & { service?: ServiceDto; onClose?: () => void }) {
  const { t, lang } = useLanguage();
  const d = t.dashboard;
  const form = useAddForm({
    id: service ? `service-${service.id}` : "service",
    initial: service
      ? {
          name: service.name,
          durationMinutes: String(service.durationMinutes),
          price: centsToPriceInput(service.priceCents, lang),
        }
      : INITIAL,
    parse,
    submit: async (body) =>
      onSaved(
        service
          ? await updateService(session.clinicId, service.id, body)
          : await createService(session.clinicId, body),
      ),
    onError: (error) => {
      const message = onError(error);
      // Sending an edit twice cannot create a duplicate.
      return service && message === "errorBusyUncertain" ? "editBusy" : message;
    },
  });

  return (
    <form noValidate onSubmit={form.handleSubmit} className="space-y-5">
      <TextField
        {...form.field("name")}
        label={d.serviceName}
        required
        readOnly={form.pending}
        maxLength={120}
        autoComplete="off"
      />
      <TextField
        {...form.field("durationMinutes")}
        label={d.duration}
        required
        readOnly={form.pending}
        inputMode="numeric"
        maxLength={5}
        autoComplete="off"
      />
      <TextField
        {...form.field("price")}
        label={`${d.price} (${d.optional})`}
        hint={d.priceHint}
        readOnly={form.pending}
        inputMode="decimal"
        maxLength={12}
        autoComplete="off"
      />
      <FormAlert message={form.formError && d[form.formError]} />
      <button
        type="submit"
        disabled={form.pending}
        className={`${primaryButton} w-full`}
      >
        {service
          ? form.pending
            ? d.serviceSaving
            : d.serviceSave
          : form.pending
            ? d.addingService
            : d.addService}
      </button>
      {onClose && (
        <button
          type="button"
          disabled={form.pending}
          onClick={onClose}
          className={`${secondaryButton} w-full`}
        >
          {d.serviceKeep}
        </button>
      )}
      <FormStatus message={form.succeeded && d.serviceAdded} />
    </form>
  );
}
