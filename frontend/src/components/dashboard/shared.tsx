"use client";

import { useRef, useState, type FormEvent, type ReactNode } from "react";
import { dictionaries, type Dictionary, type Lang } from "@/i18n/dictionaries";
import { replaceWithFrenchClinic } from "@/i18n/frenchClinic";
import { useLanguage } from "@/i18n/LanguageProvider";
import { ApiError, isRateLimited, isServiceBusy } from "@/lib/api";
import { formatCadCents } from "@/lib/currency";
import type { Session } from "@/lib/session";
import type { NotifyChannel, ServiceDto } from "@/types/api";
import { SelectField, type SelectFieldProps } from "../fields";
import { card, sectionTitle, textLink } from "../styles";

/** On garde des clés, pas des textes, pour suivre un changement de langue. */
export type MessageKey = keyof Dictionary["dashboard"];

export interface PanelProps {
  session: Session;
  services: ServiceDto[];
  /** Traite un échec d'API (session expirée, relecture) et donne le message. */
  onError: (error: unknown) => MessageKey;
}

/** Session refusée : seul 401 déconnecte. */
export function isAuthError(error: unknown): boolean {
  return error instanceof ApiError && error.status === 401;
}

/** Session valide, mais sans droit sur cette clinique : on reste connecté. */
export function isForbidden(error: unknown): boolean {
  return error instanceof ApiError && error.status === 403;
}

/** Asking again by itself is pointless: the user has to act first. */
export function isAccessDenied(error: unknown): boolean {
  return isAuthError(error) || isForbidden(error);
}

/** 402: the action needs an active subscription or a running trial. */
export function isSubscriptionRequired(error: unknown): boolean {
  return error instanceof ApiError && error.status === 402;
}

/** Sans réponse exploitable, le serveur a pu enregistrer la demande. */
export function isUncertain(error: unknown): boolean {
  return (
    error instanceof ApiError && (error.status < 300 || error.status >= 500)
  );
}

/** For an action. Reads, which change nothing, use toLoadErrorKey. */
export function toMessageKey(error: unknown): MessageKey {
  if (!(error instanceof ApiError)) return "errorGeneric";
  if (isAuthError(error)) return "errorSession";
  if (isForbidden(error)) return "errorForbidden";
  if (isSubscriptionRequired(error)) return "errorSubscription";
  if (isRateLimited(error)) return "errorRateLimited";
  if (error.code === "WAITLIST_ENTRY_INELIGIBLE") return "errorIneligible";
  if (error.code === "CONSENT_REQUIRED") return "errorConsentRequired";
  // Still uncertain (see isUncertain): the action may have been processed.
  if (isServiceBusy(error)) return "errorBusyUncertain";
  if (isUncertain(error)) return "errorUncertain";
  if (error.status === 400 || error.status === 422) return "errorInvalid";
  if (error.status === 409) return "errorConflict";
  return "errorGeneric";
}

/** For a read: nothing was changed, so a busy service needs no warning. */
export function toLoadErrorKey(error: unknown): MessageKey {
  return isServiceBusy(error) ? "errorBusy" : toMessageKey(error);
}

let translationSets: { fr: Set<string>; en: Set<string> } | null = null;

function collect(value: unknown, into: Set<string>): void {
  if (typeof value === "string") {
    if (value.includes("{clinic}")) into.add(value);
  } else if (value && typeof value === "object") {
    for (const child of Object.values(value)) collect(child, into);
  }
}

function isFrenchTemplate(template: string): boolean {
  if (!translationSets) {
    translationSets = { fr: new Set(), en: new Set() };
    collect(dictionaries.fr, translationSets.fr);
    collect(dictionaries.en, translationSets.en);
  }
  return translationSets.fr.has(template) && !translationSets.en.has(template);
}

/** Remplace les repères {nom} d'un texte du dictionnaire. */
export function fill(
  template: string,
  values: Record<string, string | number>,
  lang?: Lang,
): string {
  const french =
    typeof values.clinic === "string" &&
    (lang ? lang === "fr" : isFrenchTemplate(template));
  return replaceWithFrenchClinic(template, values, french);
}

/** Inserts the real business name as plain text, or uses the generic wording. */
export function withClinicName(
  named: string,
  fallback: string,
  clinicName: string | null | undefined,
): string {
  const name = typeof clinicName === "string" ? clinicName.trim() : "";
  return name ? fill(named, { clinic: name }) : fallback;
}

export function useServiceName(services: ServiceDto[]) {
  const { t } = useLanguage();
  return (id: number) =>
    services.find((service) => service.id === id)?.name ??
    fill(t.dashboard.serviceFallback, { id });
}

/** Une action à la fois : deux clics peuvent précéder le rendu suivant. */
export function useAction() {
  const lockRef = useRef(false);
  const [pending, setPending] = useState(false);

  async function run(action: () => Promise<void>) {
    if (lockRef.current) return;
    lockRef.current = true;
    setPending(true);
    try {
      await action();
    } finally {
      lockRef.current = false;
      setPending(false);
    }
  }

  return { pending, run };
}

export type FieldErrors<F extends string> = Partial<Record<F, MessageKey>>;

/** Soit les erreurs par champ, soit le corps à envoyer. */
export type Parsed<F extends string, B> =
  { errors: FieldErrors<F> } | { body: B };

interface AddFormOptions<F extends string, B> {
  /** Préfixe des identifiants. L'ordre des champs est celui de l'écran. */
  id: string;
  initial: Record<F, string>;
  parse: (values: Record<F, string>) => Parsed<F, B>;
  submit: (body: B) => Promise<void>;
  onError: (error: unknown) => MessageKey;
  /** Errors of the API to show on a field instead of under the form. */
  toFieldErrors?: (error: unknown, body: B) => FieldErrors<F> | null;
  /** Computes the values to show and send from those typed so far. */
  derive?: (typed: Record<F, string>) => Record<F, string>;
}

/** Saisie, validation et envoi communs aux trois formulaires d'ajout. */
export function useAddForm<F extends string, B>({
  id,
  initial,
  parse,
  submit,
  onError,
  toFieldErrors,
  derive,
}: AddFormOptions<F, B>) {
  const { t } = useLanguage();
  const [typed, setTyped] = useState(initial);
  const values = derive ? derive(typed) : typed;
  const [errors, setErrors] = useState<FieldErrors<F>>({});
  const [formError, setFormError] = useState<MessageKey | null>(null);
  const [succeeded, setSucceeded] = useState(false);
  const { pending, run } = useAction();

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    const showFieldErrors = (fieldErrors: FieldErrors<F>) => {
      setErrors(fieldErrors);
      const first = (Object.keys(initial) as F[]).find(
        (name) => fieldErrors[name],
      );
      form.querySelector<HTMLElement>(`[name="${first}"]`)?.focus();
    };
    void run(async () => {
      setFormError(null);
      setSucceeded(false);
      const parsed = parse(values);
      if ("errors" in parsed) {
        showFieldErrors(parsed.errors);
        return;
      }
      setErrors({});
      try {
        await submit(parsed.body);
        setTyped(initial);
        setSucceeded(true);
      } catch (error) {
        const fieldErrors = toFieldErrors?.(error, parsed.body);
        if (fieldErrors) showFieldErrors(fieldErrors);
        else setFormError(onError(error));
      }
    });
  }

  /** related : champs dont l'erreur dépend aussi de cette valeur. */
  function field(name: F, related: readonly F[] = []) {
    const errorKey = errors[name];
    return {
      id: `${id}-${name}`,
      name,
      value: values[name],
      error: errorKey && t.dashboard[errorKey],
      onChange: (value: string) => {
        setTyped((current) => ({ ...current, [name]: value }));
        setErrors((current) => {
          const next = { ...current };
          for (const cleared of [name, ...related]) delete next[cleared];
          return next;
        });
      },
    };
  }

  return { values, field, formError, succeeded, pending, handleSubmit };
}

export function ServiceSelect({
  services,
  ...props
}: Omit<SelectFieldProps, "label" | "children"> & { services: ServiceDto[] }) {
  const { t, lang } = useLanguage();
  return (
    <SelectField
      {...props}
      label={t.dashboard.service}
      hint={services.length === 0 ? t.dashboard.noServiceHint : undefined}
    >
      <option value="">{t.dashboard.servicePlaceholder}</option>
      {services.map((service) => (
        <option key={service.id} value={service.id}>
          {service.name}
          {service.priceCents != null &&
            ` (${formatCadCents(service.priceCents, lang)})`}
        </option>
      ))}
    </SelectField>
  );
}

export const CHANNELS: Record<NotifyChannel, MessageKey> = {
  EMAIL: "channelEmail",
  SMS: "channelSms",
  BOTH: "channelBoth",
};

/** Shorter names, for a badge next to a person. */
export const CHANNEL_BADGES: Record<NotifyChannel, MessageKey> = {
  EMAIL: "badgeEmail",
  SMS: "badgeSms",
  BOTH: "badgeBoth",
};

export type BadgeTone = "neutral" | "warning" | "success" | "danger" | "muted";

const BADGES: Record<BadgeTone, string> = {
  neutral: "bg-teal-50 text-teal-900 ring-teal-800/25",
  warning: "bg-amber-100 text-amber-950 ring-amber-700/25",
  success: "bg-emerald-100 text-emerald-950 ring-emerald-700/25",
  danger: "bg-rose-50 text-rose-900 ring-rose-700/25",
  muted: "bg-stone-100 text-stone-700 ring-stone-500/25",
};

export function Badge({
  tone,
  label,
  describedBy,
}: {
  tone: BadgeTone;
  label: string;
  /** Id of a text that completes the label. */
  describedBy?: string;
}) {
  return (
    <span
      aria-describedby={describedBy}
      className={`inline-flex shrink-0 items-center gap-1 rounded-full px-2.5 py-1 text-xs font-semibold ring-1 ring-inset ${BADGES[tone]}`}
    >
      {/* Teal and emerald are close: the check mark tells them apart. */}
      {tone === "success" && (
        <svg
          aria-hidden="true"
          viewBox="0 0 24 24"
          className="size-3"
          fill="none"
          stroke="currentColor"
          strokeWidth="3.5"
          strokeLinecap="round"
          strokeLinejoin="round"
        >
          <path d="m5 12.5 4.5 4.5L19 7.5" />
        </svg>
      )}
      {label}
    </span>
  );
}

/** Liste et formulaire : empilés sur mobile, côte à côte sur grand écran. */
export function PanelLayout({
  title,
  formId,
  formTitle,
  form,
  children,
}: {
  title: string;
  formId: string;
  formTitle: string;
  form: ReactNode;
  children: ReactNode;
}) {
  return (
    <div className="grid items-start gap-6 xl:grid-cols-[minmax(0,1fr)_22rem]">
      <section aria-labelledby={`${formId}-list-title`} className="min-w-0">
        <div className="mb-4 flex flex-wrap items-center justify-between gap-x-4">
          <h2 id={`${formId}-list-title`} className={sectionTitle}>
            {title}
          </h2>
          <a
            href={`#${formId}`}
            className={`${textLink} inline-flex min-h-11 items-center xl:hidden`}
          >
            {formTitle}
          </a>
        </div>
        {children}
      </section>
      <section
        id={formId}
        aria-labelledby={`${formId}-title`}
        className={`min-w-0 ${card}`}
      >
        <h2 id={`${formId}-title`} className={`${sectionTitle} mb-5`}>
          {formTitle}
        </h2>
        {form}
      </section>
    </div>
  );
}

/**
 * Vertical spacing that ignores the live regions while they are empty. They must
 * stay in the page for their content to be announced.
 */
export const stack = "relative space-y-4 [&>:empty]:absolute";

/** Rounded choice: practitioner filter and quick picks. */
export const pill =
  "min-h-11 min-w-11 max-w-full rounded-full border border-stone-300 bg-surface px-4 text-sm font-semibold break-words text-stone-700 transition-colors hover:border-stone-400 hover:bg-stone-50 aria-pressed:border-teal-800 aria-pressed:bg-brand aria-pressed:text-white";

export const listItem =
  "rounded-2xl border border-stone-200/90 bg-surface p-4 shadow-button sm:p-5";
export const emptyList =
  "rounded-2xl border border-dashed border-stone-400/70 bg-surface/60 px-6 py-10 text-center text-stone-700";
