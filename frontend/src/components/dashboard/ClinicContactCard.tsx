"use client";

import { useState, type FormEvent } from "react";
import { useLanguage } from "@/i18n/LanguageProvider";
import { updateClinicContact } from "@/lib/api";
import { updateSessionContact } from "@/lib/session";
import { FormAlert, FormStatus, TextField } from "../fields";
import { card, primaryButton, sectionTitle } from "../styles";
import {
  isForbidden,
  useAction,
  type FieldErrors,
  type MessageKey,
  type PanelProps,
} from "./shared";

type ContactProps = Pick<PanelProps, "session" | "onError">;
type Field = "address" | "phone";

/** Address and phone of the clinic. Only its owner can change them. */
export function ClinicContactCard({ session, onError }: ContactProps) {
  const { t } = useLanguage();
  const d = t.dashboard;
  return (
    <section aria-labelledby="clinic-contact-title" className={card}>
      <h2 id="clinic-contact-title" className={sectionTitle}>
        {d.contactTitle}
      </h2>
      <p className="mt-1 mb-5 text-stone-700">{d.contactText}</p>
      {session.role === "OWNER" ? (
        <ContactForm session={session} onError={onError} />
      ) : (
        <dl className="grid gap-4 sm:grid-cols-2">
          {(
            [
              [d.contactAddress, session.address],
              [d.contactPhone, session.phone],
            ] as const
          ).map(([label, value]) => (
            <div key={label} className="min-w-0">
              <dt className="text-sm font-medium text-stone-700">{label}</dt>
              <dd
                className={`mt-1 break-words ${value ? "font-semibold" : "text-stone-600"}`}
              >
                {value || d.contactNone}
              </dd>
            </div>
          ))}
        </dl>
      )}
    </section>
  );
}

/** Refused by the API, even at the ends of the value. */
const CONTROL = /\p{Cc}/u;

function ContactForm({ session, onError }: ContactProps) {
  const { t } = useLanguage();
  const d = t.dashboard;
  /** Fields being edited; the others show the session. */
  const [draft, setDraft] = useState<Partial<Record<Field, string>>>({});
  const [errors, setErrors] = useState<FieldErrors<Field>>({});
  const [formError, setFormError] = useState<MessageKey | null>(null);
  const [saved, setSaved] = useState(false);
  const { pending, run } = useAction();

  const values: Record<Field, string> = {
    address: draft.address ?? session.address ?? "",
    phone: draft.phone ?? session.phone ?? "",
  };

  function field(name: Field) {
    const error = errors[name];
    return {
      id: `clinic-contact-${name}`,
      name,
      value: values[name],
      error: error && d[error],
      readOnly: pending,
      onChange: (value: string) => {
        setDraft((current) => ({ ...current, [name]: value }));
        setErrors((current) => ({ ...current, [name]: undefined }));
        setSaved(false);
      },
    };
  }

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    void run(async () => {
      setFormError(null);
      setSaved(false);
      const invalid = (["address", "phone"] as const).filter((name) =>
        CONTROL.test(values[name]),
      );
      setErrors(
        Object.fromEntries(invalid.map((name) => [name, "contactControl"])),
      );
      if (invalid.length > 0) {
        form.querySelector<HTMLElement>(`[name="${invalid[0]}"]`)?.focus();
        return;
      }
      try {
        const contact = await updateClinicContact(session.clinicId, {
          address: values.address.trim() || null,
          phone: values.phone.trim() || null,
        });
        updateSessionContact(contact);
        setDraft({});
        setSaved(true);
      } catch (error) {
        const message = onError(error);
        if (isForbidden(error)) setFormError("contactForbidden");
        else {
          setFormError(
            message === "errorUncertain" ? "contactUncertain" : message,
          );
        }
      }
    });
  }

  return (
    <form noValidate onSubmit={handleSubmit} className="space-y-5">
      <div className="grid items-start gap-5 sm:grid-cols-[2fr_1fr]">
        <TextField
          {...field("address")}
          label={`${d.contactAddress} (${d.optional})`}
          maxLength={255}
          autoComplete="off"
        />
        <TextField
          {...field("phone")}
          label={`${d.contactPhone} (${d.optional})`}
          type="tel"
          maxLength={40}
          autoComplete="off"
        />
      </div>
      <FormAlert message={formError && d[formError]} />
      <button
        type="submit"
        disabled={pending}
        className={`${primaryButton} w-full sm:w-auto`}
      >
        {pending ? d.contactSaving : d.contactSave}
      </button>
      <FormStatus message={saved && d.contactSaved} />
    </form>
  );
}
