"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import {
  useEffect,
  useLayoutEffect,
  useRef,
  useState,
  type FormEvent,
  type ReactNode,
} from "react";
import type { Dictionary } from "@/i18n/dictionaries";
import { useLanguage } from "@/i18n/LanguageProvider";
import {
  acceptPublicInvitation,
  ApiError,
  getPublicInvitation,
  isRateLimited,
  isServiceBusy,
} from "@/lib/api";
import { formatDateTime } from "@/lib/datetime";
import { signIn } from "@/lib/session";
import { MIN_PASSWORD_LENGTH } from "@/lib/validation";
import type { PublicInvitationDto } from "@/types/api";
import { fill, isUncertain, useAction } from "./dashboard/shared";
import { FormAlert, PasswordField } from "./fields";
import { StatusPanel, type StatusTone } from "./StatusPanel";
import {
  card,
  narrowShell,
  noticeBox,
  primaryButton,
  secondaryButton,
} from "./styles";

/** Keys rather than texts, so that messages follow a language change. */
type MessageKey = keyof Dictionary["invite"];

/** Final states: this link can no longer create an account. */
type ClosedKind = "notFound" | "expired" | "revoked" | "used";

type InvitationState =
  | { kind: "loading" }
  | { kind: ClosedKind }
  | { kind: "loadError"; message: MessageKey }
  | { kind: "ready"; invitation: PublicInvitationDto }
  /** The account exists: the session is being opened. */
  | { kind: "opening" }
  /** The account exists, but its session could not be read. */
  | { kind: "sessionError"; message: MessageKey };

const CLOSED: Record<
  ClosedKind,
  { tone: StatusTone; title: MessageKey; text: MessageKey }
> = {
  notFound: {
    tone: "notFound",
    title: "notFoundTitle",
    text: "notFoundText",
  },
  expired: { tone: "expired", title: "expiredTitle", text: "expiredText" },
  revoked: { tone: "expired", title: "revokedTitle", text: "revokedText" },
  used: { tone: "taken", title: "usedTitle", text: "usedText" },
};

function fromInvitation(invitation: PublicInvitationDto): InvitationState {
  switch (invitation.status) {
    case "PENDING":
      return Date.parse(invitation.expiresAt) <= Date.now()
        ? { kind: "expired" }
        : { kind: "ready", invitation };
    case "ACCEPTED":
      return { kind: "used" };
    case "REVOKED":
      return { kind: "revoked" };
    case "EXPIRED":
      return { kind: "expired" };
    default:
      return { kind: "loadError", message: "errorGeneric" };
  }
}

/** State for an error that closes the invitation, null for any other error. */
function toClosedState(error: unknown): { kind: ClosedKind } | null {
  if (!(error instanceof ApiError)) return null;
  if (error.status === 404) return { kind: "notFound" };
  if (error.status === 410) return { kind: "expired" };
  if (error.code === "INVITATION_ALREADY_USED") return { kind: "used" };
  return null;
}

function toSubmitError(error: unknown): MessageKey {
  if (!(error instanceof ApiError)) return "errorGeneric";
  if (isRateLimited(error)) return "errorRateLimited";
  if (error.code === "EMAIL_ALREADY_EXISTS") return "errorEmailTaken";
  if (error.status === 400) return "errorInvalid";
  // The account may exist: trying again then answers INVITATION_ALREADY_USED.
  if (isServiceBusy(error)) return "errorBusy";
  if (isUncertain(error)) return "errorUncertain";
  return "errorGeneric";
}

/** For a read, which changes nothing. */
function toReadError(error: unknown, fallback: MessageKey): MessageKey {
  if (isRateLimited(error)) return "errorRateLimited";
  if (isServiceBusy(error)) return "errorBusy";
  return fallback;
}

export function AcceptInvitation({ token }: { token: string }) {
  const { t } = useLanguage();
  const i = t.invite;
  const router = useRouter();
  const [state, setState] = useState<InvitationState>({ kind: "loading" });
  const [attempt, setAttempt] = useState(0);
  /** Synchronous lock: two clicks can precede the next render. */
  const busyRef = useRef(false);
  /** False once the visitor has left, even if Next keeps the page mounted. */
  const shownRef = useRef(false);

  useEffect(() => {
    shownRef.current = true;
    return () => {
      shownRef.current = false;
    };
  }, []);

  useEffect(() => {
    // Next reruns effects when showing the page again: do not replace the
    // outcome of a submission that is still in progress.
    if (busyRef.current) return;
    const controller = new AbortController();
    const isStale = () => controller.signal.aborted || busyRef.current;
    getPublicInvitation(token, controller.signal).then(
      (invitation) => {
        if (!isStale()) setState(fromInvitation(invitation));
      },
      (error: unknown) => {
        if (isStale()) return;
        setState(
          toClosedState(error) ?? {
            kind: "loadError",
            message: toReadError(error, "errorLoad"),
          },
        );
      },
    );
    return () => controller.abort();
  }, [token, attempt]);

  function retryLoad() {
    setState({ kind: "loading" });
    setAttempt((current) => current + 1);
  }

  /** The account was created: only reading the session can fail. */
  async function openSession() {
    setState({ kind: "opening" });
    try {
      await signIn();
      if (shownRef.current) router.replace("/dashboard");
    } catch (error) {
      setState({
        kind: "sessionError",
        message: toReadError(error, "sessionText"),
      });
    }
  }

  /** Returns the message to show in the form, or null if it is replaced. */
  async function accept(password: string): Promise<MessageKey | null> {
    if (busyRef.current) return null;
    busyRef.current = true;
    try {
      await acceptPublicInvitation(token, { password });
      await openSession();
      return null;
    } catch (error) {
      const closed = toClosedState(error);
      if (!closed) return toSubmitError(error);
      setState(closed);
      return null;
    } finally {
      busyRef.current = false;
    }
  }

  async function retrySession() {
    if (busyRef.current) return;
    busyRef.current = true;
    try {
      await openSession();
    } finally {
      busyRef.current = false;
    }
  }

  switch (state.kind) {
    case "loading":
      return <InvitationLoading />;

    case "opening":
      return (
        <InvitationCard>
          <p role="status" className="font-medium text-stone-700">
            {i.opening}
          </p>
        </InvitationCard>
      );

    case "ready":
      return (
        <InvitationCard>
          <InvitationForm invitation={state.invitation} onAccept={accept} />
        </InvitationCard>
      );

    case "loadError":
      return (
        <InvitationCard>
          <StatusPanel
            tone="error"
            title={i.errorTitle}
            text={i[state.message]}
          >
            <button
              type="button"
              onClick={retryLoad}
              className={`${primaryButton} mt-6 w-full`}
            >
              {i.retry}
            </button>
          </StatusPanel>
        </InvitationCard>
      );

    case "sessionError":
      return (
        <InvitationCard>
          <StatusPanel
            tone="success"
            title={i.sessionTitle}
            text={i[state.message]}
          >
            <div className="mt-6 flex flex-col gap-3">
              <button
                type="button"
                onClick={() => void retrySession()}
                className={primaryButton}
              >
                {i.retry}
              </button>
              <Link href="/login" className={secondaryButton}>
                {i.login}
              </Link>
            </div>
          </StatusPanel>
        </InvitationCard>
      );

    default: {
      const { tone, title, text } = CLOSED[state.kind];
      return (
        <InvitationCard>
          {/* The key moves the focus to the title of each new state. */}
          <StatusPanel
            key={state.kind}
            tone={tone}
            title={i[title]}
            text={i[text]}
          >
            {state.kind === "used" && (
              <Link href="/login" className={`${primaryButton} mt-6 w-full`}>
                {i.login}
              </Link>
            )}
          </StatusPanel>
        </InvitationCard>
      );
    }
  }
}

type Field = "password" | "confirmPassword";

const FIELDS: readonly Field[] = ["password", "confirmPassword"];
const EMPTY: Record<Field, string> = { password: "", confirmPassword: "" };

function validate({
  password,
  confirmPassword,
}: Record<Field, string>): Partial<Record<Field, MessageKey>> {
  const errors: Partial<Record<Field, MessageKey>> = {};
  // The API refuses a blank password, whatever its length.
  if (!password.trim()) errors.password = "required";
  else if (password.length < MIN_PASSWORD_LENGTH) {
    errors.password = "passwordShort";
  }
  if (!confirmPassword) errors.confirmPassword = "required";
  else if (confirmPassword !== password) {
    errors.confirmPassword = "passwordMismatch";
  }
  return errors;
}

function InvitationForm({
  invitation,
  onAccept,
}: {
  invitation: PublicInvitationDto;
  onAccept: (password: string) => Promise<MessageKey | null>;
}) {
  const { t, lang } = useLanguage();
  const i = t.invite;
  const [values, setValues] = useState(EMPTY);
  const [errors, setErrors] = useState<Partial<Record<Field, MessageKey>>>({});
  const [formError, setFormError] = useState<MessageKey | null>(null);
  const { pending, run } = useAction();

  // Next keeps the page mounted when leaving it: do not keep the passwords.
  useLayoutEffect(() => () => setValues(EMPTY), []);

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending) return;
    const form = event.currentTarget;
    const nextErrors = validate(values);
    setErrors(nextErrors);
    setFormError(null);
    const firstInvalid = FIELDS.find((name) => nextErrors[name]);
    if (firstInvalid) {
      form
        .querySelector<HTMLInputElement>(`[name="${firstInvalid}"]`)
        ?.focus();
      return;
    }
    void run(async () => setFormError(await onAccept(values.password)));
  }

  function field(name: Field) {
    const error = errors[name];
    return {
      id: `invite-${name}`,
      name,
      autoComplete: "new-password",
      required: true,
      readOnly: pending,
      value: values[name],
      error: error && i[error],
      onChange: (value: string) => {
        setValues((current) => ({ ...current, [name]: value }));
        // The confirmation error also depends on the password.
        setErrors((current) => ({
          ...current,
          [name]: undefined,
          confirmPassword: undefined,
        }));
      },
    };
  }

  return (
    <>
      <h1 className="text-3xl leading-tight font-bold tracking-tight text-balance break-words">
        {fill(i.title, { clinic: invitation.clinicName })}
      </h1>
      <p className="mt-2 text-stone-700">{i.intro}</p>
      <dl className="mt-6 divide-y divide-stone-200 border-y border-stone-200">
        <div className="flex gap-4 py-3">
          <dt className="w-24 shrink-0 text-stone-600">{i.clinic}</dt>
          <dd className="min-w-0 font-semibold break-words">
            {invitation.clinicName}
          </dd>
        </div>
        <div className="flex gap-4 py-3">
          <dt className="w-24 shrink-0 text-stone-600">{i.email}</dt>
          <dd className="min-w-0 font-semibold break-all">
            {invitation.email}
          </dd>
        </div>
      </dl>
      <p className={`${noticeBox} mt-4 tabular-nums`}>
        {i.expires}{" "}
        <strong>{formatDateTime(invitation.expiresAt, lang)}</strong>
      </p>
      <form noValidate onSubmit={handleSubmit} className="mt-6 space-y-5">
        {/* Tells password managers which account the password belongs to. */}
        <input
          type="text"
          name="username"
          autoComplete="username"
          value={invitation.email}
          readOnly
          hidden
        />
        <PasswordField
          {...field("password")}
          label={i.password}
          hint={i.passwordHint}
        />
        <PasswordField
          {...field("confirmPassword")}
          label={i.confirmPassword}
        />
        <FormAlert message={formError && i[formError]} />
        {formError === "errorEmailTaken" && (
          <Link href="/login" className={`${secondaryButton} w-full`}>
            {i.login}
          </Link>
        )}
        <button
          type="submit"
          disabled={pending}
          className={`${primaryButton} w-full`}
        >
          {pending ? i.submitting : i.submit}
        </button>
      </form>
    </>
  );
}

function InvitationCard({ children }: { children: ReactNode }) {
  return (
    <div className={narrowShell}>
      <div className={card}>{children}</div>
    </div>
  );
}

export function InvitationLoading() {
  const { t } = useLanguage();
  return (
    <InvitationCard>
      <p role="status" className="font-medium text-stone-700">
        {t.invite.loading}
      </p>
      <div
        aria-hidden="true"
        className="mt-6 space-y-4 motion-safe:animate-pulse"
      >
        <div className="h-9 w-3/4 rounded-lg bg-stone-200" />
        <div className="h-5 w-full rounded bg-stone-200" />
        <div className="h-12 w-full rounded-xl bg-stone-200" />
        <div className="h-12 w-full rounded-xl bg-stone-200" />
      </div>
    </InvitationCard>
  );
}
