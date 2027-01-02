"use client";

import Link from "next/link";
import {
  useEffect,
  useRef,
  useState,
  type FormEvent,
  type ReactNode,
} from "react";
import type { Dictionary } from "@/i18n/dictionaries";
import { useLanguage } from "@/i18n/LanguageProvider";
import {
  ApiError,
  getPublicClinic,
  isRateLimited,
  isServiceBusy,
  joinPublicWaitlist,
  rejectedContact,
} from "@/lib/api";
import { isPatientEmail, normalizePhone } from "@/lib/validation";
import type {
  NotifyChannel,
  PublicClinicDto,
  PublicWaitlistJoinRequest,
  PublicWaitlistJoinResponse,
} from "@/types/api";
import { fill, isUncertain, useAction, withClinicName } from "./dashboard/shared";
import { CheckboxField, FormAlert, SelectField, TextField } from "./fields";
import { usePublishClinicName } from "./PatientClinicProvider";
import { StatusPanel } from "./StatusPanel";
import {
  card,
  infoBox,
  narrowShell,
  primaryButton,
  secondaryButton,
  textLink,
} from "./styles";

/** On garde des clés, pas des textes, pour suivre un changement de langue. */
type MessageKey = keyof Dictionary["publicWaitlist"];

type WaitlistState =
  | { kind: "loading" }
  | { kind: "notFound" }
  | { kind: "loadError"; message: MessageKey }
  /** Clinique trouvée ; sans service, l'inscription n'est pas ouverte. */
  | { kind: "ready"; clinic: PublicClinicDto }
  | {
      kind: "joined";
      result: PublicWaitlistJoinResponse;
      /** Coordonnées envoyées, que la réponse ne reprend pas. */
      request: PublicWaitlistJoinRequest;
    }
  | { kind: "alreadyJoined"; clinicName: string; serviceName: string };

interface Values {
  serviceId: string;
  patientName: string;
  notifyChannel: NotifyChannel;
  patientEmail: string;
  patientPhone: string;
  emailConsent: boolean;
  smsConsent: boolean;
}

const INITIAL: Values = {
  serviceId: "",
  patientName: "",
  notifyChannel: "EMAIL",
  patientEmail: "",
  patientPhone: "",
  emailConsent: false,
  smsConsent: false,
};

const CHANNELS: readonly { value: NotifyChannel; label: MessageKey }[] = [
  { value: "EMAIL", label: "channelEmail" },
  { value: "SMS", label: "channelSms" },
  { value: "BOTH", label: "channelBoth" },
];

const JOINED_TEXTS: Record<NotifyChannel, MessageKey> = {
  EMAIL: "joinedTextEmail",
  SMS: "joinedTextSms",
  BOTH: "joinedTextBoth",
};

const needsEmail = (channel: NotifyChannel) => channel !== "SMS";
const needsPhone = (channel: NotifyChannel) => channel !== "EMAIL";

type FieldErrors = Partial<Record<keyof Values, MessageKey>>;

/** Champs dans l'ordre de l'écran, pour placer le focus. */
const FIELDS: readonly (keyof Values)[] = [
  "serviceId",
  "patientName",
  "notifyChannel",
  "patientEmail",
  "patientPhone",
  "emailConsent",
  "smsConsent",
];

/** Un champ masqué par le choix du canal n'est ni validé ni envoyé. */
function parse(
  values: Values,
): { errors: FieldErrors } | { body: PublicWaitlistJoinRequest } {
  const errors: FieldErrors = {};
  const { notifyChannel } = values;
  const patientName = values.patientName.trim();
  const email = values.patientEmail.trim();
  const phone = values.patientPhone.trim();
  const normalizedPhone = normalizePhone(phone);

  if (!values.serviceId) errors.serviceId = "serviceRequired";
  if (!patientName) errors.patientName = "required";
  if (needsEmail(notifyChannel)) {
    if (!email) errors.patientEmail = "required";
    else if (!isPatientEmail(email)) errors.patientEmail = "emailInvalid";
    if (!values.emailConsent) errors.emailConsent = "consentRequired";
  }
  if (needsPhone(notifyChannel)) {
    if (!phone) errors.patientPhone = "required";
    else if (!normalizedPhone) errors.patientPhone = "phoneInvalid";
    if (!values.smsConsent) errors.smsConsent = "consentRequired";
  }

  if (Object.keys(errors).length > 0) return { errors };
  return {
    body: {
      serviceId: Number(values.serviceId),
      patientName,
      notifyChannel,
      ...(needsEmail(notifyChannel) && { patientEmail: email }),
      ...(needsPhone(notifyChannel) &&
        normalizedPhone && { patientPhone: normalizedPhone }),
      // Every channel used was accepted above.
      consent: true,
    },
  };
}

function toMessageKey(error: unknown): MessageKey {
  if (!(error instanceof ApiError)) return "errorGeneric";
  if (isRateLimited(error)) return "errorRateLimited";
  // Sending again is safe: the API tells if the patient already joined.
  if (isServiceBusy(error)) return "errorBusy";
  // Sans réponse exploitable, l'inscription a pu être enregistrée.
  if (isUncertain(error)) return "errorUncertain";
  if (error.status === 404) return "errorNotFound";
  if (error.status === 400 || error.status === 422) return "errorInvalid";
  return "errorGeneric";
}

function toLoadErrorKey(error: unknown): MessageKey {
  if (isRateLimited(error)) return "errorRateLimited";
  if (isServiceBusy(error)) return "errorBusy";
  return "loadErrorText";
}

function knownClinicName(state: WaitlistState): string | null {
  switch (state.kind) {
    case "ready":
      return state.clinic.clinicName;
    case "joined":
      return state.result.clinicName;
    case "alreadyJoined":
      return state.clinicName;
    default:
      return null;
  }
}

export function PublicWaitlistForm({ clinicSlug }: { clinicSlug: string }) {
  const { t } = useLanguage();
  const p = t.publicWaitlist;
  const [state, setState] = useState<WaitlistState>({ kind: "loading" });
  /** Gardées ici pour survivre à un rechargement de la clinique. */
  const [values, setValues] = useState(INITIAL);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    // Next peut masquer puis réafficher la page en relançant les effets : seule
    // l'attente est remplacée, jamais un formulaire ou une inscription.
    const settle = (next: WaitlistState) => {
      if (controller.signal.aborted) return;
      setState((current) => (current.kind === "loading" ? next : current));
    };
    getPublicClinic(clinicSlug, controller.signal).then(
      (clinic) => settle({ kind: "ready", clinic }),
      (error: unknown) =>
        settle(
          error instanceof ApiError && error.status === 404
            ? { kind: "notFound" }
            : { kind: "loadError", message: toLoadErrorKey(error) },
        ),
    );
    return () => controller.abort();
  }, [clinicSlug, attempt]);

  usePublishClinicName(knownClinicName(state));

  function reload() {
    setState({ kind: "loading" });
    setAttempt((current) => current + 1);
  }

  switch (state.kind) {
    case "loading":
      return <WaitlistLoading />;

    case "notFound":
      return (
        <WaitlistCard>
          <StatusPanel
            tone="notFound"
            title={p.notFoundTitle}
            text={p.notFoundText}
          />
        </WaitlistCard>
      );

    case "loadError":
      return (
        <WaitlistCard>
          <h1 className="text-2xl font-bold tracking-tight text-balance">
            {p.loadErrorTitle}
          </h1>
          <div className="mt-4">
            <FormAlert message={p[state.message]} />
          </div>
          <button
            type="button"
            onClick={reload}
            className={`${primaryButton} mt-6 w-full`}
          >
            {p.retry}
          </button>
        </WaitlistCard>
      );

    case "ready":
      return (
        <WaitlistCard>
          {state.clinic.services.length === 0 ? (
            <StatusPanel
              tone="expired"
              title={p.closedTitle}
              text={withClinicName(
                p.closedText,
                p.closedTextFallback,
                state.clinic.clinicName,
              )}
            />
          ) : (
            <JoinForm
              clinicSlug={clinicSlug}
              clinic={state.clinic}
              values={values}
              onChange={(change) =>
                setValues((current) => ({ ...current, ...change }))
              }
              // Le bouton de rechargement a disparu : le titre prend le focus.
              focusTitle={attempt > 0}
              onReload={reload}
              onSettled={setState}
            />
          )}
        </WaitlistCard>
      );

    case "joined": {
      const { result, request } = state;
      return (
        <WaitlistCard>
          <StatusPanel
            tone="success"
            title={p.joinedTitle}
            text={p[JOINED_TEXTS[request.notifyChannel]]}
          >
            <Details
              rows={[
                { label: p.clinic, value: result.clinicName },
                { label: p.service, value: result.serviceName },
                { label: p.email, value: request.patientEmail },
                { label: p.phone, value: request.patientPhone },
              ]}
            />
            <p className={`${infoBox} mt-4`}>
              {p.joinedNext}
            </p>
          </StatusPanel>
        </WaitlistCard>
      );
    }

    case "alreadyJoined":
      return (
        <WaitlistCard>
          <StatusPanel
            tone="success"
            title={p.alreadyTitle}
            text={withClinicName(p.alreadyTextNamed, p.alreadyText, state.clinicName)}
          >
            <Details
              rows={[
                { label: p.clinic, value: state.clinicName },
                { label: p.service, value: state.serviceName },
              ]}
            />
          </StatusPanel>
        </WaitlistCard>
      );
  }
}

interface JoinFormProps {
  clinicSlug: string;
  clinic: PublicClinicDto;
  values: Values;
  onChange: (change: Partial<Values>) => void;
  focusTitle: boolean;
  onReload: () => void;
  /** Issue définitive : l'inscription est enregistrée. */
  onSettled: (state: WaitlistState) => void;
}

function JoinForm({
  clinicSlug,
  clinic: { clinicName, services },
  values: entered,
  onChange,
  focusTitle,
  onReload,
  onSettled,
}: JoinFormProps) {
  const { t } = useLanguage();
  const p = t.publicWaitlist;
  const [errors, setErrors] = useState<FieldErrors>({});
  const [formError, setFormError] = useState<MessageKey | null>(null);
  const { pending, run } = useAction();
  const titleRef = useRef<HTMLHeadingElement>(null);

  useEffect(() => {
    if (focusTitle) titleRef.current?.focus();
  }, [focusTitle]);

  // Un service unique est choisi d'office. Un service disparu après un
  // rechargement est à choisir de nouveau.
  const service =
    services.length === 1
      ? services[0]
      : services.find(({ id }) => String(id) === entered.serviceId);
  const values: Values = {
    ...entered,
    serviceId: service ? String(service.id) : "",
  };
  const channel = values.notifyChannel;

  function change(next: Partial<Values>, cleared: readonly (keyof Values)[]) {
    onChange(next);
    setErrors((current) => {
      const remaining = { ...current };
      for (const name of cleared) delete remaining[name];
      return remaining;
    });
  }

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    void run(async () => {
      setFormError(null);
      const parsed = parse(values);
      if ("errors" in parsed) {
        setErrors(parsed.errors);
        const first = FIELDS.find((name) => parsed.errors[name]);
        form.querySelector<HTMLElement>(`[name="${first}"]`)?.focus();
        return;
      }
      setErrors({});
      try {
        const result = await joinPublicWaitlist(clinicSlug, parsed.body);
        onSettled({ kind: "joined", result, request: parsed.body });
      } catch (error) {
        // Peut aussi suivre un envoi réussi dont la réponse s'est perdue.
        if (
          error instanceof ApiError &&
          error.code === "WAITLIST_ALREADY_JOINED"
        ) {
          onSettled({
            kind: "alreadyJoined",
            clinicName,
            serviceName: service?.name ?? "",
          });
          return;
        }
        const rejected = rejectedContact(error, parsed.body);
        if (rejected) {
          const name = rejected === "SMS" ? "patientPhone" : "patientEmail";
          setErrors({
            [name]: rejected === "SMS" ? "phoneRejected" : "emailRejected",
          });
          form.querySelector<HTMLElement>(`[name="${name}"]`)?.focus();
          return;
        }
        setFormError(toMessageKey(error));
      }
    });
  }

  function textField(name: "patientName" | "patientEmail" | "patientPhone") {
    const errorKey = errors[name];
    return {
      id: `waitlist-${name}`,
      name,
      required: true,
      readOnly: pending,
      value: values[name],
      error: errorKey && p[errorKey],
      onChange: (value: string) => change({ [name]: value }, [name]),
    };
  }

  function consentField(name: "emailConsent" | "smsConsent", label: MessageKey) {
    const errorKey = errors[name];
    return {
      id: `waitlist-${name}`,
      name,
      label: fill(p[label], { clinic: clinicName }),
      checked: values[name],
      disabled: pending,
      error:
        errorKey === "consentRequired"
          ? withClinicName(p.consentRequiredNamed, p.consentRequired, clinicName)
          : errorKey && p[errorKey],
      onChange: (checked: boolean) => change({ [name]: checked }, [name]),
    };
  }

  return (
    <>
      <h1
        ref={titleRef}
        tabIndex={-1}
        className="outline-none"
      >
        <span className="block font-semibold text-teal-800">{p.title}</span>
        {/* Keeps the two lines apart for screen readers. */}
        <span className="sr-only">, </span>
        <span className="mt-1 block text-3xl leading-tight font-bold tracking-tight text-balance break-words">
          {clinicName}
        </span>
      </h1>
      <p className="mt-3 text-stone-700">{p.intro}</p>

      <form noValidate onSubmit={handleSubmit} className="mt-6 space-y-5">
        <SelectField
          id="waitlist-serviceId"
          name="serviceId"
          label={p.service}
          required
          disabled={pending}
          value={values.serviceId}
          error={errors.serviceId && p[errors.serviceId]}
          onChange={(serviceId) => change({ serviceId }, ["serviceId"])}
        >
          {services.length > 1 && (
            <option value="">{p.servicePlaceholder}</option>
          )}
          {services.map(({ id, name, durationMinutes }) => (
            <option key={id} value={id}>
              {fill(p.serviceOption, { name, minutes: durationMinutes })}
            </option>
          ))}
        </SelectField>
        <TextField
          {...textField("patientName")}
          label={p.patientName}
          autoComplete="name"
          maxLength={150}
        />
        <fieldset disabled={pending} className="min-w-0">
          <legend className="mb-1.5 text-[0.9375rem] font-medium text-stone-800">{p.channel}</legend>
          <div className="space-y-2">
            {CHANNELS.map(({ value, label }) => (
              <label
                key={value}
                className="flex min-h-13 cursor-pointer items-center gap-3 rounded-xl border border-stone-500 bg-surface px-3.5 py-2 font-medium transition-colors hover:border-stone-700 has-checked:border-teal-800 has-checked:bg-teal-50 has-checked:ring-1 has-checked:ring-teal-800 has-disabled:cursor-not-allowed"
              >
                <input
                  type="radio"
                  name="notifyChannel"
                  value={value}
                  checked={channel === value}
                  onChange={() =>
                    change(
                      {
                        notifyChannel: value,
                        // A box that is hidden must be checked again.
                        ...(!needsEmail(value) && { emailConsent: false }),
                        ...(!needsPhone(value) && { smsConsent: false }),
                      },
                      [
                        "patientEmail",
                        "patientPhone",
                        "emailConsent",
                        "smsConsent",
                      ],
                    )
                  }
                  className="size-5 shrink-0 accent-teal-800"
                />
                {p[label]}
              </label>
            ))}
          </div>
        </fieldset>
        {needsEmail(channel) && (
          <TextField
            {...textField("patientEmail")}
            label={p.email}
            type="email"
            autoComplete="email"
            maxLength={255}
          />
        )}
        {needsPhone(channel) && (
          <TextField
            {...textField("patientPhone")}
            label={p.phone}
            type="tel"
            autoComplete="tel"
            maxLength={32}
          />
        )}
        <div className="space-y-2">
          {needsEmail(channel) && (
            <CheckboxField {...consentField("emailConsent", "consentEmail")} />
          )}
          {needsPhone(channel) && (
            <CheckboxField {...consentField("smsConsent", "consentSms")} />
          )}
          <p className="text-[0.9375rem] text-stone-700">
            {p.consentPrivacy}{" "}
            <Link
              href="/privacy"
              target="_blank"
              rel="noopener noreferrer"
              className={`${textLink} inline-block py-3`}
            >
              {p.consentPrivacyLink}
              <span className="sr-only"> ({p.newTab})</span>
            </Link>
          </p>
        </div>
        <FormAlert
          message={
            formError === "errorNotFound"
              ? withClinicName(p.errorNotFoundNamed, p.errorNotFound, clinicName)
              : formError && p[formError]
          }
        />
        {formError === "errorNotFound" && (
          <button
            type="button"
            onClick={onReload}
            className={`${secondaryButton} w-full`}
          >
            {p.reloadClinic}
          </button>
        )}
        <button
          type="submit"
          disabled={pending}
          className={`${primaryButton} w-full text-lg`}
        >
          {pending ? p.submitting : p.submit}
        </button>
        <p role="status" className="sr-only">
          {pending ? p.submitting : ""}
        </p>
      </form>
    </>
  );
}

function WaitlistCard({ children }: { children: ReactNode }) {
  return (
    <div className={narrowShell}>
      <div className={card}>{children}</div>
    </div>
  );
}

export function WaitlistLoading() {
  const { t } = useLanguage();
  return (
    <WaitlistCard>
      <p role="status" className="font-medium text-stone-700">
        {t.publicWaitlist.loading}
      </p>
      <div
        aria-hidden="true"
        className="mt-6 space-y-4 motion-safe:animate-pulse"
      >
        <div className="h-9 w-3/4 rounded-lg bg-stone-200" />
        <div className="h-5 w-full rounded bg-stone-200" />
        <div className="h-12 w-full rounded-xl bg-stone-200" />
        <div className="h-12 w-full rounded-xl bg-stone-200" />
        <div className="h-12 w-full rounded-xl bg-stone-200" />
      </div>
    </WaitlistCard>
  );
}

/** Les lignes sans valeur sont omises. */
function Details({
  rows,
}: {
  rows: { label: string; value: string | undefined }[];
}) {
  return (
    <dl className="mt-6 divide-y divide-stone-200 border-y border-stone-200">
      {rows.map(
        ({ label, value }) =>
          value && (
            <div key={label} className="flex gap-4 py-3">
              <dt className="w-24 shrink-0 text-stone-600">{label}</dt>
              <dd className="min-w-0 font-semibold break-words">{value}</dd>
            </div>
          ),
      )}
    </dl>
  );
}
