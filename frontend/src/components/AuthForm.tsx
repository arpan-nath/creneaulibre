"use client";

import Link from "next/link";
import {
  useRef,
  useState,
  type FormEvent,
  type InputHTMLAttributes,
  type KeyboardEvent,
} from "react";
import type { Dictionary } from "@/i18n/dictionaries";
import { useLanguage } from "@/i18n/LanguageProvider";
import { ApiError, loginClinic, registerClinic } from "@/lib/api";
import { saveSession } from "@/lib/session";
import { StatusPanel } from "./StatusPanel";
import { card, primaryButton } from "./styles";

type Mode = "login" | "register";
type Field = "clinicName" | "email" | "password";
/** On garde des clés, pas des textes, pour suivre un changement de langue. */
type MessageKey = keyof Dictionary["auth"];
type FieldErrors = Partial<Record<Field, MessageKey>>;

const MODES: readonly Mode[] = ["login", "register"];
const FIELDS: readonly Field[] = ["clinicName", "email", "password"];
const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
const MIN_PASSWORD_LENGTH = 8;

function validate(mode: Mode, values: Record<Field, string>): FieldErrors {
  const errors: FieldErrors = {};
  if (mode === "register" && !values.clinicName.trim()) {
    errors.clinicName = "required";
  }
  const email = values.email.trim();
  if (!email) errors.email = "required";
  else if (!EMAIL_PATTERN.test(email)) errors.email = "emailInvalid";

  if (!values.password) errors.password = "required";
  else if (values.password.length < MIN_PASSWORD_LENGTH) {
    errors.password = "passwordShort";
  }
  return errors;
}

/** Le contrat ne précise pas les erreurs d'auth : on se fie au statut HTTP. */
function toMessageKey(error: unknown, mode: Mode): MessageKey {
  if (!(error instanceof ApiError)) return "errorGeneric";
  if (error.status === 0) return "errorNetwork";
  if (mode === "login" && (error.status === 401 || error.status === 403)) {
    return "errorCredentials";
  }
  if (mode === "register" && error.status === 409) return "errorEmailTaken";
  if (error.status === 400 || error.status === 422) return "errorInvalid";
  return "errorGeneric";
}

export function AuthForm() {
  const { t } = useLanguage();
  const [mode, setMode] = useState<Mode>("login");
  const [values, setValues] = useState<Record<Field, string>>({
    clinicName: "",
    email: "",
    password: "",
  });
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({});
  const [formError, setFormError] = useState<MessageKey | null>(null);
  const [loading, setLoading] = useState(false);
  const [signedInEmail, setSignedInEmail] = useState<string | null>(null);
  const formRef = useRef<HTMLFormElement>(null);
  const submittingRef = useRef(false);

  function changeMode(next: Mode) {
    if (next === mode || loading) return;
    setMode(next);
    setFieldErrors({});
    setFormError(null);
  }

  function handleTabKeys(event: KeyboardEvent<HTMLDivElement>) {
    let next: Mode;
    if (event.key === "ArrowLeft" || event.key === "ArrowRight") {
      next = mode === "login" ? "register" : "login";
    } else if (event.key === "Home") next = "login";
    else if (event.key === "End") next = "register";
    else return;
    event.preventDefault();
    if (loading) return;
    changeMode(next);
    document.getElementById(`tab-${next}`)?.focus();
  }

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (submittingRef.current) return;

    const errors = validate(mode, values);
    setFieldErrors(errors);
    setFormError(null);
    const firstInvalid = FIELDS.find((field) => errors[field]);
    if (firstInvalid) {
      formRef.current
        ?.querySelector<HTMLInputElement>(`[name="${firstInvalid}"]`)
        ?.focus();
      return;
    }

    submittingRef.current = true;
    setLoading(true);
    const credentials = {
      email: values.email.trim(),
      password: values.password,
    };
    try {
      const session =
        mode === "login"
          ? await loginClinic(credentials)
          : await registerClinic({
              clinicName: values.clinicName.trim(),
              ...credentials,
            });
      saveSession(session);
      setValues({ clinicName: "", email: "", password: "" });
      setSignedInEmail(session.email);
    } catch (error) {
      setFormError(toMessageKey(error, mode));
    } finally {
      submittingRef.current = false;
      setLoading(false);
    }
  }

  function fieldProps(name: Field) {
    const errorKey = fieldErrors[name];
    return {
      name,
      value: values[name],
      error: errorKey && t.auth[errorKey],
      readOnly: loading,
      onChange: (value: string) => {
        setValues((current) => ({ ...current, [name]: value }));
        setFieldErrors((current) => ({ ...current, [name]: undefined }));
      },
    };
  }

  if (signedInEmail !== null) {
    return (
      <div className="mx-auto max-w-md px-4 py-8 sm:py-14">
        <div className={card}>
          <StatusPanel
            tone="success"
            title={
              mode === "login" ? t.auth.loginSuccess : t.auth.registerSuccess
            }
            text={t.auth.successText}
          >
            <p className="mt-4 text-stone-700">
              {t.auth.signedInAs}{" "}
              <strong className="break-all">{signedInEmail}</strong>
            </p>
            <Link href="/" className={`${primaryButton} mt-6 w-full`}>
              {t.auth.backHome}
            </Link>
          </StatusPanel>
        </div>
      </div>
    );
  }

  const isLogin = mode === "login";
  const idleLabel = isLogin ? t.auth.loginSubmit : t.auth.registerSubmit;
  const loadingLabel = isLogin ? t.auth.loginLoading : t.auth.registerLoading;

  return (
    <div className="mx-auto max-w-md px-4 py-8 sm:py-14">
      <h1 className="mb-6 text-3xl font-bold tracking-tight">{t.auth.title}</h1>
      <div className={card}>
        <div
          role="tablist"
          aria-label={t.auth.modes}
          onKeyDown={handleTabKeys}
          className="mb-6 grid grid-cols-2 rounded-lg bg-stone-100 p-1"
        >
          {MODES.map((tab) => (
            <button
              key={tab}
              id={`tab-${tab}`}
              type="button"
              role="tab"
              aria-selected={mode === tab}
              aria-controls="auth-panel"
              tabIndex={mode === tab ? 0 : -1}
              disabled={loading}
              onClick={() => changeMode(tab)}
              className="min-h-11 rounded-md font-semibold text-stone-600 hover:text-stone-900 aria-selected:bg-white aria-selected:text-teal-800 aria-selected:shadow-sm"
            >
              {tab === "login" ? t.auth.loginTab : t.auth.registerTab}
            </button>
          ))}
        </div>

        <div id="auth-panel" role="tabpanel" aria-labelledby={`tab-${mode}`}>
          <form
            ref={formRef}
            noValidate
            onSubmit={handleSubmit}
            className="space-y-5"
          >
            {!isLogin && (
              <TextField
                {...fieldProps("clinicName")}
                label={t.auth.clinicName}
                autoComplete="organization"
                maxLength={150}
              />
            )}
            <TextField
              {...fieldProps("email")}
              label={t.auth.email}
              type="email"
              autoComplete="email"
              maxLength={255}
            />
            <TextField
              {...fieldProps("password")}
              label={t.auth.password}
              hint={isLogin ? undefined : t.auth.passwordHint}
              type="password"
              autoComplete={isLogin ? "current-password" : "new-password"}
            />
            <div role="alert">
              {formError && (
                <p className="rounded-lg border border-red-200 bg-red-50 p-3 text-red-800">
                  {t.auth[formError]}
                </p>
              )}
            </div>
            <button
              type="submit"
              disabled={loading}
              className={`${primaryButton} w-full`}
            >
              {loading ? loadingLabel : idleLabel}
            </button>
          </form>
        </div>
      </div>
    </div>
  );
}

interface TextFieldProps
  extends Omit<InputHTMLAttributes<HTMLInputElement>, "onChange"> {
  name: Field;
  label: string;
  hint?: string;
  error?: string;
  onChange: (value: string) => void;
}

function TextField({
  name,
  label,
  hint,
  error,
  onChange,
  ...input
}: TextFieldProps) {
  const id = `auth-${name}`;
  const note = error ?? hint;

  return (
    <div>
      <label htmlFor={id} className="mb-1.5 block font-medium">
        {label}
      </label>
      <input
        {...input}
        id={id}
        name={name}
        required
        aria-invalid={error ? true : undefined}
        aria-describedby={note ? `${id}-note` : undefined}
        onChange={(event) => onChange(event.target.value)}
        className="min-h-12 w-full rounded-lg border border-stone-500 bg-white px-3 text-base aria-invalid:border-red-700"
      />
      {note && (
        <p
          id={`${id}-note`}
          className={`mt-1.5 text-sm ${error ? "text-red-700" : "text-stone-600"}`}
        >
          {note}
        </p>
      )}
    </div>
  );
}
