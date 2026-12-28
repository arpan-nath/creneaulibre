"use client";

import Link from "next/link";
import {
  useCallback,
  useLayoutEffect,
  useRef,
  useState,
  type ChangeEvent,
  type FormEvent,
} from "react";
import type { Dictionary } from "@/i18n/dictionaries";
import { useLanguage } from "@/i18n/LanguageProvider";
import {
  ApiError,
  getCalendarFeed,
  getServices,
  importCalendarIcs,
  isRateLimited,
  rotateCalendarFeedToken,
} from "@/lib/api";
import {
  expireSession,
  refreshSession,
  type AuthenticatedState,
} from "@/lib/session";
import type {
  CalendarFeedDto,
  CalendarImportIcsRequest,
  CalendarImportIcsResponse,
  ServiceDto,
} from "@/types/api";
import { ClinicPage, useClinicData } from "../dashboard/ClinicPage";
import { ConfirmAction } from "../dashboard/ConfirmAction";
import { ShareLink } from "../dashboard/ShareLink";
import {
  emptyList,
  fill,
  isAuthError,
  isForbidden,
  isUncertain,
  ServiceSelect,
  useAction,
} from "../dashboard/shared";
import { FormAlert, FormStatus, TextAreaField, TextField } from "../fields";
import { RequireSession } from "../RequireSession";
import { card, primaryButton, secondaryButton } from "../styles";

/** Keys rather than texts, so that messages follow a language change. */
type MessageKey = keyof Dictionary["calendar"];

interface CalendarData {
  feed: CalendarFeedDto;
  services: ServiceDto[];
}

export function CalendarSync() {
  const { t } = useLanguage();
  return (
    <RequireSession loadingLabel={t.calendar.loading}>
      {(auth) => (
        // The key drops the previous account's data when the account changes.
        <ClinicCalendar
          key={`${auth.session.clinicId}-${auth.session.email}`}
          auth={auth}
        />
      )}
    </RequireSession>
  );
}

function ClinicCalendar({
  auth: { session, epoch },
}: {
  auth: AuthenticatedState;
}) {
  const { clinicId } = session;
  const { t } = useLanguage();
  const c = t.calendar;
  const read = useCallback(
    async (signal: AbortSignal): Promise<CalendarData> => {
      const [feed, services] = await Promise.all([
        getCalendarFeed(clinicId, signal),
        getServices(clinicId, signal),
      ]);
      return { feed, services };
    },
    [clinicId],
  );
  const source = useClinicData(read, epoch);

  async function rotate() {
    const feed = await rotateCalendarFeedToken(clinicId);
    source.update((data) => ({ ...data, feed }));
  }

  function toRotateError(error: unknown): MessageKey {
    if (isAuthError(error)) expireSession(epoch);
    else if (isForbidden(error)) {
      // The displayed role may be out of date.
      void refreshSession();
      return "rotateOwnerOnly";
    } else if (isRateLimited(error)) return "errorRateLimited";
    else if (isUncertain(error)) {
      // The link may have changed: read it again.
      source.refresh();
      return "rotateUncertain";
    }
    return "errorGeneric";
  }

  function toImportError(error: unknown): MessageKey {
    if (isAuthError(error)) expireSession(epoch);
    else if (isForbidden(error)) return "errorForbidden";
    else if (isRateLimited(error)) return "errorRateLimited";
    else if (isUncertain(error)) return "errorUncertain";
    else if (error instanceof ApiError) {
      if (error.status === 404) {
        source.refresh();
        return "errorNotFound";
      }
      if (error.status === 400) return "errorInvalid";
      if (error.status === 413) return "contentTooLarge";
    }
    return "errorGeneric";
  }

  return (
    <ClinicPage
      title={c.title}
      session={session}
      source={source}
      loadingLabel={c.loading}
      loadFailed={c.loadFailed}
    >
      {({ feed, services }) => (
        <div className="grid items-start gap-6 lg:grid-cols-2">
          <FeedCard
            feed={feed}
            canRotate={session.role === "OWNER"}
            onRotate={rotate}
            toError={toRotateError}
          />
          <section
            aria-labelledby="calendar-import-title"
            className={`min-w-0 ${card}`}
          >
            <h2 id="calendar-import-title" className="text-xl font-semibold tracking-tight">
              {c.importTitle}
            </h2>
            <p className="mt-2 mb-5 text-stone-700">{c.importText}</p>
            {services.length === 0 ? (
              <div className={emptyList}>
                <p>{c.noServices}</p>
                <Link
                  href="/dashboard?tab=services"
                  className={`${secondaryButton} mt-4`}
                >
                  {c.noServicesLink}
                </Link>
              </div>
            ) : (
              <ImportForm
                services={services}
                onImport={(body) => importCalendarIcs(clinicId, body)}
                toError={toImportError}
              />
            )}
          </section>
        </div>
      )}
    </ClinicPage>
  );
}

/** Steps are separated by line breaks in the dictionary. */
const GUIDES: readonly {
  title: MessageKey;
  steps: MessageKey;
  note?: MessageKey;
}[] = [
  { title: "google", steps: "googleSteps", note: "googleNote" },
  { title: "apple", steps: "appleSteps" },
  { title: "outlook", steps: "outlookSteps", note: "outlookNote" },
];

function FeedCard({
  feed: { feedUrl, timezone },
  canRotate,
  onRotate,
  toError,
}: {
  feed: CalendarFeedDto;
  canRotate: boolean;
  onRotate: () => Promise<void>;
  toError: (error: unknown) => MessageKey;
}) {
  const { t } = useLanguage();
  const c = t.calendar;
  /** Outcome of the last rotation; error is null on success. */
  const [outcome, setOutcome] = useState<{ error: MessageKey | null } | null>(
    null,
  );
  const outcomeRef = useRef<HTMLDivElement>(null);

  // Next keeps the page mounted when leaving it: do not show an old outcome
  // when coming back.
  useLayoutEffect(() => () => setOutcome(null), []);

  async function rotate() {
    if (!canRotate) return;
    setOutcome(null);
    let error: MessageKey | null = null;
    try {
      await onRotate();
    } catch (cause) {
      error = toError(cause);
    }
    setOutcome({ error });
    // The confirm button is about to disappear.
    outcomeRef.current?.focus();
  }

  return (
    <section
      aria-labelledby="calendar-feed-title"
      className={`min-w-0 ${card}`}
    >
      <h2 id="calendar-feed-title" className="text-xl font-semibold tracking-tight">
        {c.feedTitle}
      </h2>
      <p className="mt-2 text-stone-700">{c.feedText}</p>
      <dl className="mt-5 divide-y divide-stone-200 border-y border-stone-200">
        <div className="py-3">
          <dt className="text-stone-600">{c.feedUrl}</dt>
          <dd className="mt-1.5 rounded-xl bg-stone-100 p-3 font-mono text-xs break-all">{feedUrl}</dd>
        </div>
        <div className="py-3">
          <dt className="text-stone-600">{c.timezone}</dt>
          <dd className="mt-1 font-semibold break-words">{timezone}</dd>
        </div>
      </dl>
      {/* The key drops the state of a copy of the previous link. */}
      <ShareLink
        key={feedUrl}
        path={feedUrl}
        resolve={() => feedUrl}
        target={c.feedUrl}
        label={c.feedUrl}
        canOpen={false}
      />
      <p className="mt-4 rounded-xl border border-amber-300/80 bg-amber-50 p-3 text-sm text-amber-950">
        {c.feedPrivate}
      </p>

      <h3 className="mt-7 mb-2 font-semibold tracking-tight">{c.setupTitle}</h3>
      <div className="divide-y divide-stone-200 border-y border-stone-200">
        {GUIDES.map(({ title, steps, note }) => (
          <details key={title}>
            <summary className="min-h-11 cursor-pointer rounded-lg py-2.5 font-semibold text-teal-800 hover:text-teal-950">
              {c[title]}
            </summary>
            <ol className="list-decimal space-y-1 pb-3 pl-5 text-stone-700">
              {c[steps].split("\n").map((step) => (
                <li key={step}>{step}</li>
              ))}
            </ol>
            {note && <p className="pb-3 text-sm text-stone-600">{c[note]}</p>}
          </details>
        ))}
      </div>

      <div className="mt-5">
        {canRotate ? (
          <ConfirmAction
            label={c.rotate}
            target={c.feedUrl}
            question={c.rotateQuestion}
            confirmLabel={c.rotateConfirm}
            pendingLabel={c.rotating}
            onConfirm={rotate}
          />
        ) : (
          <p className="text-sm text-stone-600">{c.rotateOwnerOnly}</p>
        )}
      </div>
      <div
        ref={outcomeRef}
        tabIndex={-1}
        className={`outline-none ${outcome ? "mt-3" : ""}`}
      >
        <FormStatus message={outcome && !outcome.error && c.rotated} />
        <FormAlert message={outcome?.error && c[outcome.error]} />
      </div>
    </section>
  );
}

/** Limit of the API for icsContent, in UTF-8 bytes. */
const MAX_ICS_BYTES = 256 * 1024;

const isTooLarge = (content: string) =>
  new TextEncoder().encode(content).length > MAX_ICS_BYTES;

type ImportField = "serviceId" | "practitionerName" | "content";

type ImportErrors = Partial<Record<ImportField, MessageKey>>;

/** The file replaces the pasted text for as long as it is selected. */
interface IcsFile {
  name: string;
  content: string;
}

function checkContent(content: string): MessageKey | null {
  if (!content.trim()) return "contentRequired";
  if (isTooLarge(content)) return "contentTooLarge";
  return /BEGIN:VCALENDAR/i.test(content) ? null : "contentInvalid";
}

function ImportForm({
  services,
  onImport,
  toError,
}: {
  services: ServiceDto[];
  onImport: (
    body: CalendarImportIcsRequest,
  ) => Promise<CalendarImportIcsResponse>;
  toError: (error: unknown) => MessageKey;
}) {
  const { t } = useLanguage();
  const c = t.calendar;
  const [serviceId, setServiceId] = useState("");
  const [practitionerName, setPractitionerName] = useState("");
  const [text, setText] = useState("");
  const [file, setFile] = useState<IcsFile | null>(null);
  const [reading, setReading] = useState(false);
  const [errors, setErrors] = useState<ImportErrors>({});
  const [formError, setFormError] = useState<MessageKey | null>(null);
  const [result, setResult] = useState<CalendarImportIcsResponse | null>(null);
  const { pending, run } = useAction();
  const fileInputRef = useRef<HTMLInputElement>(null);
  /** Last file chosen, to ignore a slower read of a previous one. */
  const latestFileRef = useRef<File | null>(null);

  function setError(name: ImportField, error?: MessageKey) {
    setErrors((current) => ({ ...current, [name]: error }));
  }

  async function handleFile(event: ChangeEvent<HTMLInputElement>) {
    const chosen = event.target.files?.[0];
    // Lets the same file be chosen again, for example once corrected.
    event.target.value = "";
    if (!chosen) return;
    latestFileRef.current = chosen;
    setFile(null);
    setResult(null);
    setFormError(null);
    if (chosen.size > MAX_ICS_BYTES) {
      setReading(false);
      setError("content", "contentTooLarge");
      return;
    }
    setError("content");
    setReading(true);
    let next: IcsFile | null = null;
    let error: MessageKey | null;
    try {
      next = { name: chosen.name, content: await chosen.text() };
      error = checkContent(next.content);
    } catch {
      error = "fileUnreadable";
    }
    if (latestFileRef.current !== chosen) return;
    setReading(false);
    if (error) setError("content", error);
    else setFile(next);
  }

  function clearFile() {
    setFile(null);
    setError("content");
    // The button that was used disappears with the file.
    fileInputRef.current?.focus();
  }

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (reading) return;
    const form = event.currentTarget;
    void run(async () => {
      setFormError(null);
      setResult(null);
      // A textarea normalizes line breaks, but iCalendar requires CRLF.
      const icsContent = file?.content ?? text.replace(/\r?\n/g, "\r\n");
      const practitioner = practitionerName.trim();
      const nextErrors: ImportErrors = {};
      // The service may have disappeared since it was chosen.
      if (!services.some(({ id }) => String(id) === serviceId)) {
        nextErrors.serviceId = "required";
      }
      const contentError = checkContent(icsContent);
      if (contentError) nextErrors.content = contentError;
      setErrors(nextErrors);
      const firstInvalid = Object.keys(nextErrors)[0];
      if (firstInvalid) {
        form.querySelector<HTMLElement>(`[name="${firstInvalid}"]`)?.focus();
        return;
      }
      try {
        const response = await onImport({
          serviceId: Number(serviceId),
          icsContent,
          ...(practitioner && { practitionerName: practitioner }),
        });
        setResult(response);
        setFile(null);
        setText("");
      } catch (error) {
        setFormError(toError(error));
      }
    });
  }

  return (
    <>
      <form noValidate onSubmit={handleSubmit} className="space-y-5">
        <ServiceSelect
          id="import-serviceId"
          name="serviceId"
          services={services}
          required
          disabled={pending}
          value={serviceId}
          error={errors.serviceId && c[errors.serviceId]}
          onChange={(value) => {
            setServiceId(value);
            setError("serviceId");
          }}
        />
        <TextField
          id="import-practitionerName"
          name="practitionerName"
          label={c.practitioner}
          hint={c.practitionerHint}
          readOnly={pending}
          maxLength={150}
          autoComplete="off"
          value={practitionerName}
          onChange={setPractitionerName}
        />
        <fieldset className="min-w-0">
          <legend className="mb-1.5 font-medium">{c.source}</legend>
          <div className="flex flex-col gap-2 sm:flex-row sm:flex-wrap">
            {/* The native control is hidden because the browser writes its
                text in its own language, not in the one chosen here. */}
            <label
              className={`${secondaryButton} relative has-focus-visible:outline-3 has-focus-visible:outline-offset-2 has-focus-visible:outline-teal-600 ${
                pending ? "cursor-not-allowed text-stone-500" : "cursor-pointer"
              }`}
            >
              {file ? c.changeFile : c.chooseFile}
              <input
                ref={fileInputRef}
                type="file"
                accept=".ics,text/calendar"
                disabled={pending}
                aria-describedby="import-file-hint import-file-status"
                onChange={(event) => void handleFile(event)}
                className="sr-only"
              />
            </label>
            {file && (
              <button
                type="button"
                disabled={pending}
                onClick={clearFile}
                className={secondaryButton}
              >
                {c.clearFile}
              </button>
            )}
          </div>
          <p id="import-file-hint" className="mt-1.5 text-sm text-stone-600">
            {c.fileHint}
          </p>
          <p
            id="import-file-status"
            role="status"
            className="text-sm font-semibold break-all text-emerald-800"
          >
            {reading && c.readingFile}
            {file && fill(c.fileSelected, { name: file.name })}
          </p>
          <div role="alert">
            {errors.content && (
              <p
                id="import-content-error"
                className="mt-1.5 text-sm text-rose-700"
              >
                {c[errors.content]}
              </p>
            )}
          </div>
          {!file && (
            <div className="mt-4">
              <TextAreaField
                id="import-content"
                name="content"
                label={c.paste}
                rows={6}
                readOnly={pending}
                spellCheck={false}
                autoComplete="off"
                autoCapitalize="none"
                placeholder="BEGIN:VCALENDAR…"
                aria-invalid={errors.content ? true : undefined}
                describedBy={errors.content && "import-content-error"}
                value={text}
                onChange={(value) => {
                  setText(value);
                  setError("content");
                }}
              />
            </div>
          )}
        </fieldset>
        <FormAlert message={formError && c[formError]} />
        <button
          type="submit"
          disabled={pending || reading}
          className={`${primaryButton} w-full`}
        >
          {pending ? c.submitting : c.submit}
        </button>
      </form>
      {/* The container stays in the page so that its content is announced. */}
      <div role="status">{result && <ImportSummary result={result} />}</div>
    </>
  );
}

function ImportSummary({ result }: { result: CalendarImportIcsResponse }) {
  const { t } = useLanguage();
  const c = t.calendar;
  const counts = [
    { label: c.imported, value: result.importedCount },
    { label: c.skippedDuplicates, value: result.skippedDuplicates },
    { label: c.skippedPast, value: result.skippedPast },
  ];

  return (
    <div className="mt-5 rounded-xl border border-emerald-200 bg-emerald-50 p-4 text-emerald-950">
      <h3 className="font-semibold tracking-tight">{c.resultTitle}</h3>
      <p className="mt-1">
        {result.importedCount > 0 ? c.resultSome : c.resultNone}
      </p>
      <dl className="mt-4 grid gap-2 sm:grid-cols-3">
        {counts.map(({ label, value }) => (
          <div
            key={label}
            className="flex items-center justify-between gap-3 rounded-xl bg-surface p-3 sm:flex-col-reverse sm:items-start sm:justify-end"
          >
            <dt className="text-sm">{label}</dt>
            <dd className="text-2xl font-bold tabular-nums">{value}</dd>
          </div>
        ))}
      </dl>
      <Link
        href="/dashboard"
        className={`${secondaryButton} mt-4 w-full sm:w-auto`}
      >
        {c.viewSlots}
      </Link>
    </div>
  );
}
