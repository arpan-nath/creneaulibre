"use client";

import { useRouter } from "next/navigation";
import {
  useEffect,
  useRef,
  useState,
  type FormEvent,
  type KeyboardEvent,
} from "react";
import type { Dictionary } from "@/i18n/dictionaries";
import { useLanguage } from "@/i18n/LanguageProvider";
import {
  ApiError,
  isRateLimited,
  loginClinic,
  registerClinic,
} from "@/lib/api";
import { signIn, useSession } from "@/lib/session";
import { EMAIL_PATTERN } from "@/lib/validation";
import { FormAlert, TextField } from "./fields";
import { card, primaryButton } from "./styles";

type Mode = "login" | "register";
type Field = "clinicName" | "email" | "password";
/** On garde des clés, pas des textes, pour suivre un changement de langue. */
type MessageKey = keyof Dictionary["auth"];
type FieldErrors = Partial<Record<Field, MessageKey>>;

const MODES: readonly Mode[] = ["login", "register"];
const FIELDS: readonly Field[] = ["clinicName", "email", "password"];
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
  else if (
    mode === "register" &&
    values.password.length < MIN_PASSWORD_LENGTH
  ) {
    errors.password = "passwordShort";
  }
  return errors;
}

function toMessageKey(error: unknown, mode: Mode): MessageKey {
  if (!(error instanceof ApiError)) return "errorGeneric";
  if (isRateLimited(error)) return "errorRateLimited";
  if (error.status === 0) return "errorNetwork";
  if (mode === "login" && (error.status === 401 || error.status === 403)) {
    return "errorCredentials";
  }
  if (mode === "register") {
    if (error.code === "EMAIL_ALREADY_EXISTS") return "errorEmailTaken";
    if (error.code === "CLINIC_SLUG_EXISTS") return "errorClinicTaken";
    if (error.status === 409) return "errorConflict";
  }
  if (error.status === 400 || error.status === 422) return "errorInvalid";
  return "errorGeneric";
}

export function AuthForm() {
  const { t } = useLanguage();
  const router = useRouter();
  const signedIn = useSession().status === "authenticated";
  const [mode, setMode] = useState<Mode>("login");
  const [values, setValues] = useState<Record<Field, string>>({
    clinicName: "",
    email: "",
    password: "",
  });
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({});
  const [formError, setFormError] = useState<MessageKey | null>(null);
  const [loading, setLoading] = useState(false);
  const formRef = useRef<HTMLFormElement>(null);
  const submittingRef = useRef(false);

  // Covers arriving signed in, a successful sign-in, and another tab.
  useEffect(() => {
    if (signedIn) router.replace("/dashboard");
  }, [signedIn, router]);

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
      if (mode === "login") await loginClinic(credentials);
      else {
        await registerClinic({
          clinicName: values.clinicName.trim(),
          ...credentials,
        });
      }
      await openSession();
    } catch (error) {
      setFormError(toMessageKey(error, mode));
    } finally {
      submittingRef.current = false;
      setLoading(false);
    }
  }

  /** The credentials were accepted: only reading the session can fail. */
  async function openSession() {
    try {
      await signIn();
      setValues({ clinicName: "", email: "", password: "" });
    } catch (error) {
      // The account now exists, so trying again means signing in.
      setMode("login");
      setFormError(
        isRateLimited(error) ? "errorRateLimited" : "errorSessionOpen",
      );
    }
  }

  function fieldProps(name: Field) {
    const errorKey = fieldErrors[name];
    return {
      id: `auth-${name}`,
      name,
      required: true,
      value: values[name],
      error: errorKey && t.auth[errorKey],
      readOnly: loading,
      onChange: (value: string) => {
        setValues((current) => ({ ...current, [name]: value }));
        setFieldErrors((current) => ({ ...current, [name]: undefined }));
      },
    };
  }

  if (signedIn) {
    return (
      <div className="mx-auto max-w-md px-4 py-8 sm:py-14">
        <p role="status" className="font-medium text-stone-700">
          {t.auth.redirecting}
        </p>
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
            <FormAlert message={formError && t.auth[formError]} />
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
