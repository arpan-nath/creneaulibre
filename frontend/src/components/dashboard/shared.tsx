"use client";

import { useRef, useState, type FormEvent, type ReactNode } from "react";
import type { Dictionary } from "@/i18n/dictionaries";
import { useLanguage } from "@/i18n/LanguageProvider";
import { ApiError, isRateLimited } from "@/lib/api";
import type { Session } from "@/lib/session";
import type { NotifyChannel, ServiceDto } from "@/types/api";
import { SelectField, type SelectFieldProps } from "../fields";
import { card } from "../styles";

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

export function toMessageKey(error: unknown): MessageKey {
  if (!(error instanceof ApiError)) return "errorGeneric";
  if (isAuthError(error)) return "errorSession";
  if (isForbidden(error)) return "errorForbidden";
  if (isSubscriptionRequired(error)) return "errorSubscription";
  if (isRateLimited(error)) return "errorRateLimited";
  if (error.code === "WAITLIST_ENTRY_INELIGIBLE") return "errorIneligible";
  if (isUncertain(error)) return "errorUncertain";
  if (error.status === 400 || error.status === 422) return "errorInvalid";
  if (error.status === 409) return "errorConflict";
  return "errorGeneric";
}

/** Remplace les repères {nom} d'un texte du dictionnaire. */
export function fill(
  template: string,
  values: Record<string, string | number>,
): string {
  return template.replace(/\{(\w+)\}/g, (_, key: string) =>
    String(values[key] ?? ""),
  );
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
  | { errors: FieldErrors<F> }
  | { body: B };

interface AddFormOptions<F extends string, B> {
  /** Préfixe des identifiants. L'ordre des champs est celui de l'écran. */
  id: string;
  initial: Record<F, string>;
  parse: (values: Record<F, string>) => Parsed<F, B>;
  submit: (body: B) => Promise<void>;
  onError: (error: unknown) => MessageKey;
}

/** Saisie, validation et envoi communs aux trois formulaires d'ajout. */
export function useAddForm<F extends string, B>({
  id,
  initial,
  parse,
  submit,
  onError,
}: AddFormOptions<F, B>) {
  const { t } = useLanguage();
  const [values, setValues] = useState(initial);
  const [errors, setErrors] = useState<FieldErrors<F>>({});
  const [formError, setFormError] = useState<MessageKey | null>(null);
  const [succeeded, setSucceeded] = useState(false);
  const { pending, run } = useAction();

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    void run(async () => {
      setFormError(null);
      setSucceeded(false);
      const parsed = parse(values);
      if ("errors" in parsed) {
        setErrors(parsed.errors);
        const first = (Object.keys(initial) as F[]).find(
          (name) => parsed.errors[name],
        );
        form.querySelector<HTMLElement>(`[name="${first}"]`)?.focus();
        return;
      }
      setErrors({});
      try {
        await submit(parsed.body);
        setValues(initial);
        setSucceeded(true);
      } catch (error) {
        setFormError(onError(error));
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
        setValues((current) => ({ ...current, [name]: value }));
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
  const { t } = useLanguage();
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

export type BadgeTone = "neutral" | "warning" | "success" | "muted";

const BADGES: Record<BadgeTone, string> = {
  neutral: "bg-indigo-100 text-indigo-800",
  warning: "bg-amber-100 text-amber-900",
  success: "bg-emerald-100 text-emerald-800",
  muted: "bg-stone-200 text-stone-700",
};

export function Badge({ tone, label }: { tone: BadgeTone; label: string }) {
  return (
    <span
      className={`shrink-0 rounded-full px-2.5 py-1 text-xs font-semibold ${BADGES[tone]}`}
    >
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
    <div className="grid items-start gap-6 lg:grid-cols-[minmax(0,1fr)_22rem]">
      <section aria-labelledby={`${formId}-list-title`} className="min-w-0">
        <div className="mb-4 flex flex-wrap items-center justify-between gap-x-4">
          <h2 id={`${formId}-list-title`} className="text-xl font-bold">
            {title}
          </h2>
          <a
            href={`#${formId}`}
            className="inline-flex min-h-11 items-center font-semibold text-teal-800 underline underline-offset-4 lg:hidden"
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
        <h2 id={`${formId}-title`} className="mb-5 text-xl font-bold">
          {formTitle}
        </h2>
        {form}
      </section>
    </div>
  );
}

export const listItem = "rounded-xl border border-stone-200 bg-white p-4";
export const emptyList =
  "rounded-xl border border-dashed border-stone-300 p-6 text-center text-stone-600";
