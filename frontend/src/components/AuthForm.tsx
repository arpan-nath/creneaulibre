"use client";

import { useRouter, useSearchParams } from "next/navigation";
import {
  useEffect,
  useEffectEvent,
  useRef,
  useState,
  type FormEvent,
  type KeyboardEvent,
  type ReactNode,
} from "react";
import type { Dictionary } from "@/i18n/dictionaries";
import { useLanguage } from "@/i18n/LanguageProvider";
import {
  ApiError,
  isRateLimited,
  isServiceBusy,
  loginClinic,
  registerClinic,
} from "@/lib/api";
import { loginUrl, safeNextPath } from "@/lib/nextPath";
import { signIn, useSession } from "@/lib/session";
import { EMAIL_PATTERN, MIN_PASSWORD_LENGTH } from "@/lib/validation";
import { FormAlert, PasswordField, TextField } from "./fields";
import {
  card,
  primaryButton,
  segmentItem,
  segmentTrack,
  skeleton,
  textLink,
} from "./styles";
import { useDemoLogin } from "./useDemoLogin";

type Mode = "login" | "register";
type Field = "clinicName" | "email" | "password";
/** On garde des clés, pas des textes, pour suivre un changement de langue. */
type MessageKey = keyof Dictionary["auth"];
type FieldErrors = Partial<Record<Field, MessageKey>>;

const MODES: readonly Mode[] = ["login", "register"];
const FIELDS: readonly Field[] = ["clinicName", "email", "password"];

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
  if (isServiceBusy(error)) return "errorBusy";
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

/**
 * The mode lives in the URL, so that a link to ?mode=register always works,
 * even when Next shows again a page it had kept mounted. So does the page to
 * open afterwards, which a change of mode keeps.
 */
function setMode(mode: Mode) {
  // The visitor may have left while a request was running.
  if (window.location.pathname !== "/login") return;
  const next = new URLSearchParams(window.location.search).get("next");
  window.history.replaceState(null, "", loginUrl(safeNextPath(next), mode));
}

export function AuthForm() {
  const { t } = useLanguage();
  const router = useRouter();
  const signedIn = useSession().status === "authenticated";
  const params = useSearchParams();
  const mode: Mode = params.get("mode") === "register" ? "register" : "login";
  const destination = safeNextPath(params.get("next")) ?? "/dashboard";
  const [values, setValues] = useState<Record<Field, string>>({
    clinicName: "",
    email: "",
    password: "",
  });
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({});
  const [formError, setFormError] = useState<MessageKey | null>(null);
  const [submitting, setSubmitting] = useState(false);
  // Once signed in, the effect below opens the destination.
  const demo = useDemoLogin();
  const loading = submitting || demo.pending;
  const formRef = useRef<HTMLFormElement>(null);
  const submittingRef = useRef(false);

  // Not a dependency below: leaving clears ?next, which must not redirect again.
  const leave = useEffectEvent(() => router.replace(destination));

  // Covers arriving signed in, a successful sign-in, and another tab.
  useEffect(() => {
    if (signedIn) leave();
  }, [signedIn]);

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
    if (submittingRef.current || demo.pending) return;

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
    setSubmitting(true);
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
      setSubmitting(false);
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
      if (isRateLimited(error)) setFormError("errorRateLimited");
      else if (isServiceBusy(error)) setFormError("errorBusy");
      else setFormError("errorSessionOpen");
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

  function startDemo() {
    if (submittingRef.current) return;
    setFieldErrors({});
    setFormError(null);
    void demo.start();
  }

  if (signedIn) {
    return (
      <AuthShell>
        <p role="status" className="font-medium text-stone-700">
          {t.auth.redirecting}
        </p>
      </AuthShell>
    );
  }

  const isLogin = mode === "login";
  const idleLabel = isLogin ? t.auth.loginSubmit : t.auth.registerSubmit;
  const loadingLabel = isLogin ? t.auth.loginLoading : t.auth.registerLoading;

  return (
    <AuthShell>
      <div className={card}>
        <div
          role="tablist"
          aria-label={t.auth.modes}
          onKeyDown={handleTabKeys}
          className={`${segmentTrack} mb-6 grid grid-cols-2`}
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
              className={`${segmentItem} aria-selected:bg-surface aria-selected:text-teal-900 aria-selected:shadow-button`}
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
            <PasswordField
              {...fieldProps("password")}
              label={t.auth.password}
              hint={isLogin ? undefined : t.auth.passwordHint}
              autoComplete={isLogin ? "current-password" : "new-password"}
            />
            <FormAlert message={formError && t.auth[formError]} />
            <button
              type="submit"
              disabled={loading}
              className={`${primaryButton} w-full`}
            >
              {submitting ? loadingLabel : idleLabel}
            </button>
            {!isLogin && (
              <p className="text-center text-sm text-stone-600">
                {t.auth.trialNote}
              </p>
            )}
          </form>
        </div>

        <div className="mt-6 flex items-center gap-3 text-sm text-stone-600">
          <span aria-hidden="true" className="h-px flex-1 bg-stone-200" />
          {t.auth.or}
          <span aria-hidden="true" className="h-px flex-1 bg-stone-200" />
        </div>
        <button
          type="button"
          disabled={loading}
          onClick={startDemo}
          className={`${textLink} mt-2 min-h-11 w-full disabled:cursor-not-allowed disabled:text-stone-600 disabled:no-underline`}
        >
          {demo.pending ? t.demo.starting : t.demo.loginCta}
        </button>
        <p role="status" className="sr-only">
          {demo.pending && t.demo.starting}
        </p>
        <div className={demo.error ? "mt-3" : undefined}>
          <FormAlert message={demo.error && t.demo[demo.error]} />
        </div>
      </div>
    </AuthShell>
  );
}

function AuthShell({ children }: { children: ReactNode }) {
  const { t } = useLanguage();
  return (
    <div className="mx-auto w-full max-w-md px-4 py-8 sm:py-14">
      <h1 className="text-3xl font-bold tracking-tight">{t.auth.title}</h1>
      <p className="mt-2 mb-6 text-stone-700">{t.auth.intro}</p>
      {children}
    </div>
  );
}

export function AuthLoading() {
  const { t } = useLanguage();
  return (
    <AuthShell>
      <div className={card}>
        <p role="status" className="sr-only">
          {t.auth.loading}
        </p>
        <div aria-hidden="true" className="space-y-6">
          <div className={`${skeleton} h-13 w-full`} />
          <div className={`${skeleton} h-12 w-full`} />
          <div className={`${skeleton} h-12 w-full`} />
          <div className={`${skeleton} h-12 w-full`} />
        </div>
      </div>
    </AuthShell>
  );
}
