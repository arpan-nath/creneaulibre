"use client";

import { useState } from "react";
import type {
  InputHTMLAttributes,
  ReactNode,
  SelectHTMLAttributes,
  TextareaHTMLAttributes,
} from "react";
import { useLanguage } from "@/i18n/LanguageProvider";

const control =
  "min-h-12 w-full min-w-0 rounded-xl border border-stone-500 bg-surface px-3.5 text-base text-stone-900 transition-colors placeholder:text-stone-500 hover:border-stone-700 aria-invalid:border-rose-700 aria-invalid:bg-rose-50/40 read-only:cursor-default disabled:bg-stone-100";

interface FieldProps {
  id: string;
  name: string;
  label: string;
  hint?: string;
  error?: string;
  /** Identifiant d'une note partagée par plusieurs champs. */
  describedBy?: string;
  onChange: (value: string) => void;
}

function describe(
  id: string,
  note: string | undefined,
  error: string | undefined,
  describedBy: string | undefined,
) {
  const ids = [note && `${id}-note`, describedBy].filter(Boolean);
  return {
    "aria-invalid": error ? true : undefined,
    "aria-describedby": ids.length > 0 ? ids.join(" ") : undefined,
  };
}

function FieldLayout({
  id,
  label,
  hint,
  error,
  children,
}: Pick<FieldProps, "id" | "label" | "hint" | "error"> & {
  children: ReactNode;
}) {
  const note = error ?? hint;
  return (
    <div className="min-w-0">
      <label htmlFor={id} className="mb-1.5 block text-[0.9375rem] font-medium text-stone-800">
        {label}
      </label>
      {children}
      {note && (
        <p
          id={`${id}-note`}
          className={`mt-1.5 text-sm ${error ? "text-rose-700" : "text-stone-600"}`}
        >
          {note}
        </p>
      )}
    </div>
  );
}

export type TextFieldProps = FieldProps &
  Omit<InputHTMLAttributes<HTMLInputElement>, keyof FieldProps>;

export function TextField({
  id,
  name,
  label,
  hint,
  error,
  describedBy,
  onChange,
  ...input
}: TextFieldProps) {
  return (
    <FieldLayout id={id} label={label} hint={hint} error={error}>
      <input
        {...input}
        {...describe(id, error ?? hint, error, describedBy)}
        id={id}
        name={name}
        onChange={(event) => onChange(event.target.value)}
        className={control}
      />
    </FieldLayout>
  );
}

/**
 * Password that can be read while typing. Always masked again once sent
 * (readOnly), so that no browser stores it as ordinary text.
 */
export function PasswordField({
  id,
  name,
  label,
  hint,
  error,
  describedBy,
  onChange,
  ...input
}: Omit<TextFieldProps, "type">) {
  const { t } = useLanguage();
  const [shown, setShown] = useState(false);
  const visible = shown && !input.readOnly;
  return (
    <FieldLayout id={id} label={label} hint={hint} error={error}>
      <div className="relative">
        <input
          {...input}
          {...describe(id, error ?? hint, error, describedBy)}
          id={id}
          name={name}
          type={visible ? "text" : "password"}
          autoCapitalize="none"
          autoCorrect="off"
          spellCheck={false}
          onChange={(event) => onChange(event.target.value)}
          className={`${control} pr-26`}
        />
        <button
          type="button"
          aria-controls={id}
          onClick={() => setShown(!visible)}
          className="absolute inset-y-0.5 right-0.5 min-w-11 rounded-[0.625rem] px-3 text-sm font-semibold text-teal-800 hover:underline"
        >
          {visible ? t.auth.hidePassword : t.auth.showPassword}
          <span className="sr-only">, {label}</span>
        </button>
      </div>
    </FieldLayout>
  );
}

export type SelectFieldProps = FieldProps &
  Omit<SelectHTMLAttributes<HTMLSelectElement>, keyof FieldProps>;

export function SelectField({
  id,
  name,
  label,
  hint,
  error,
  describedBy,
  onChange,
  children,
  ...select
}: SelectFieldProps) {
  return (
    <FieldLayout id={id} label={label} hint={hint} error={error}>
      <select
        {...select}
        {...describe(id, error ?? hint, error, describedBy)}
        id={id}
        name={name}
        onChange={(event) => onChange(event.target.value)}
        className={control}
      >
        {children}
      </select>
    </FieldLayout>
  );
}

export type TextAreaFieldProps = FieldProps &
  Omit<TextareaHTMLAttributes<HTMLTextAreaElement>, keyof FieldProps>;

export function TextAreaField({
  id,
  name,
  label,
  hint,
  error,
  describedBy,
  onChange,
  ...textarea
}: TextAreaFieldProps) {
  return (
    <FieldLayout id={id} label={label} hint={hint} error={error}>
      <textarea
        {...describe(id, error ?? hint, error, describedBy)}
        {...textarea}
        id={id}
        name={name}
        onChange={(event) => onChange(event.target.value)}
        className={`${control} block py-2`}
      />
    </FieldLayout>
  );
}

/** Le conteneur reste dans la page pour que son contenu soit annoncé. */
export function FormAlert({ message }: { message: ReactNode }) {
  return (
    <div role="alert">
      {message && (
        <p className="rounded-xl border border-rose-200 bg-rose-50 p-3 break-words text-rose-800">
          {message}
        </p>
      )}
    </div>
  );
}

export function FormStatus({ message }: { message: ReactNode }) {
  return (
    <div role="status">
      {message && (
        <p className="rounded-xl border border-emerald-200 bg-emerald-50 p-3 break-words text-emerald-900">
          {message}
        </p>
      )}
    </div>
  );
}
