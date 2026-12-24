"use client";

import { useLanguage } from "@/i18n/LanguageProvider";
import { createService } from "@/lib/api";
import type { CreateServiceRequest, ServiceDto } from "@/types/api";
import { FormAlert, FormStatus, TextField } from "../fields";
import { primaryButton } from "../styles";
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

type Field = "name" | "durationMinutes";

const INITIAL: Record<Field, string> = { name: "", durationMinutes: "" };

function parse(
  values: Record<Field, string>,
): Parsed<Field, CreateServiceRequest> {
  const errors: FieldErrors<Field> = {};
  const name = values.name.trim();
  const duration = values.durationMinutes.trim();
  const durationMinutes = /^\d+$/.test(duration) ? Number(duration) : 0;

  if (!name) errors.name = "required";
  if (!duration) errors.durationMinutes = "required";
  else if (durationMinutes <= 0) errors.durationMinutes = "durationInvalid";

  if (Object.keys(errors).length > 0) return { errors };
  const body: CreateServiceRequest = { name, durationMinutes };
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
    <PanelLayout
      title={d.servicesTab}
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
              <span className="min-w-0 font-semibold break-words">
                {service.name}
              </span>
              <span className="shrink-0 text-stone-600 tabular-nums">
                {fill(d.minutes, { count: service.durationMinutes })}
              </span>
            </li>
          ))}
        </ul>
      )}
    </PanelLayout>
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
      onSaved(await createService(session.token, session.clinicId, body)),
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
