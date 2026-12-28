"use client";

import { useLanguage } from "@/i18n/LanguageProvider";
import { createService } from "@/lib/api";
import { formatCadCents, parsePriceToCents } from "@/lib/currency";
import type { CreateServiceRequest, ServiceDto } from "@/types/api";
import { FormAlert, FormStatus, TextField } from "../fields";
import { primaryButton } from "../styles";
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
  const { t, lang } = useLanguage();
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
              <li
                key={service.id}
                className={`${listItem} flex items-center justify-between gap-4`}
              >
                <div className="min-w-0">
                  <p className="font-semibold break-words">{service.name}</p>
                  <p className="mt-0.5 text-sm text-stone-600 tabular-nums">
                    {fill(d.minutes, { count: service.durationMinutes })}
                  </p>
                </div>
                {service.priceCents == null ? (
                  <span className="shrink-0 text-sm text-stone-600">
                    {d.priceNone}
                  </span>
                ) : (
                  <span className="shrink-0 rounded-full bg-teal-50 px-3 py-1 font-semibold text-teal-900 tabular-nums ring-1 ring-teal-800/20 ring-inset">
                    {formatCadCents(service.priceCents, lang)}
                  </span>
                )}
              </li>
            ))}
          </ul>
        )}
      </PanelLayout>
      <ClinicContactCard session={session} onError={onError} />
    </div>
  );
}

function ServiceForm({
  session,
  onError,
  onSaved,
}: Pick<PanelProps, "session" | "onError"> & {
  onSaved: (service: ServiceDto) => void;
}) {
  const { t } = useLanguage();
  const d = t.dashboard;
  const form = useAddForm({
    id: "service",
    initial: INITIAL,
    parse,
    submit: async (body) =>
      onSaved(await createService(session.clinicId, body)),
    onError,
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
        {form.pending ? d.addingService : d.addService}
      </button>
      <FormStatus message={form.succeeded && d.serviceAdded} />
    </form>
  );
}
