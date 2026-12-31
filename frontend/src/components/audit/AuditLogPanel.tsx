"use client";

import Link from "next/link";
import { useEffect, useRef, useState, type ReactNode } from "react";
import { useLanguage } from "@/i18n/LanguageProvider";
import { getAuditLogs, isRateLimited } from "@/lib/api";
import {
  AUDIT_ACTIONS,
  AUDIT_ENTITY_TYPES,
  auditActionLabel,
  auditActionTone,
  auditActorLabel,
  auditEntityTypeLabel,
  formatAuditDetails,
  formatAuditEntity,
  NO_AUDIT_FILTERS,
  toAuditLogParams,
  type AuditFilters,
} from "@/lib/audit";
import { formatDateTime } from "@/lib/datetime";
import { expireSession, refreshSession } from "@/lib/session";
import type {
  AuditLogItem,
  AuditLogPageResponse,
  UserRole,
} from "@/types/api";
import { RoleBadge } from "../dashboard/DashboardNav";
import {
  Badge,
  emptyList,
  fill,
  isAuthError,
  isForbidden,
} from "../dashboard/shared";
import { FormAlert, SelectField, TextField } from "../fields";
import { LoadingCard } from "../RequireSession";
import {
  card,
  primaryButton,
  secondaryButton,
  sectionTitle,
} from "../styles";

/** The API enforces the role: this only avoids a request bound to fail. */
export function AuditLogPanel({
  role,
  epoch,
}: {
  role: UserRole;
  epoch: number;
}) {
  return role === "OWNER" ? <OwnerAuditLog epoch={epoch} /> : <RestrictedAccess />;
}

function RestrictedAccess() {
  const { t } = useLanguage();
  const m = t.audit;
  return (
    <section aria-labelledby="audit-restricted-title" className={card}>
      <h2 id="audit-restricted-title" className={sectionTitle}>
        {m.restrictedTitle}
      </h2>
      <p className="mt-2 max-w-prose text-stone-700">{m.restrictedText}</p>
      <Link
        href="/dashboard"
        className={`${primaryButton} mt-6 w-full sm:w-auto`}
      >
        {m.backToDashboard}
      </Link>
    </section>
  );
}

/** Outcome of the last read that ended, with the request it answers. */
interface Outcome {
  request: string;
  error: "forbidden" | "rateLimited" | "unknown" | null;
}

/** Last page that was read, with the filters it answers. */
interface Success {
  filterKey: string;
  data: AuditLogPageResponse;
}

function OwnerAuditLog({ epoch }: { epoch: number }) {
  const { t } = useLanguage();
  const m = t.audit;
  const d = t.dashboard;
  const [filters, setFilters] = useState(NO_AUDIT_FILTERS);
  const [page, setPage] = useState(0);
  /** Changes to read the same page again. */
  const [version, setVersion] = useState(0);
  const [outcome, setOutcome] = useState<Outcome | null>(null);
  /** Kept when a later read fails. */
  const [success, setSuccess] = useState<Success | null>(null);
  const titleRef = useRef<HTMLHeadingElement>(null);

  const params = toAuditLogParams(filters, page);
  const rangeInvalid = Boolean(
    params.from && params.to && params.from > params.to,
  );
  // As text, so that a render or a half-typed date does not start a new read.
  const query = JSON.stringify(params);
  const filterKey = JSON.stringify(toAuditLogParams(filters, 0));
  const request = `${version} ${query}`;
  const loading = outcome?.request !== request;

  useEffect(() => {
    if (rangeInvalid) return;
    const controller = new AbortController();
    const { signal } = controller;
    getAuditLogs(JSON.parse(query), signal).then(
      (data) => {
        if (signal.aborted) return;
        setSuccess({ filterKey, data });
        setOutcome({ request, error: null });
      },
      (cause: unknown) => {
        if (signal.aborted) return;
        if (isAuthError(cause)) {
          expireSession(epoch);
          return;
        }
        if (isForbidden(cause)) {
          // The displayed role is out of date.
          void refreshSession();
          setOutcome({ request, error: "forbidden" });
          return;
        }
        setOutcome({
          request,
          error: isRateLimited(cause) ? "rateLimited" : "unknown",
        });
      },
    );
    return () => controller.abort();
  }, [query, filterKey, request, rangeInvalid, epoch]);

  if (outcome?.error === "forbidden") return <RestrictedAccess />;

  const error = loading ? null : outcome.error;
  // After a failure, events that do not match the filters would be misleading.
  const data =
    success && (!error || success.filterKey === filterKey)
      ? success.data
      : null;
  const errorMessage =
    error === "rateLimited" ? d.errorRateLimited : m.loadFailed;
  const filtered = Object.values(filters).some(Boolean);

  function refresh() {
    setVersion((current) => current + 1);
  }

  function changeFilters(change: Partial<AuditFilters>) {
    setFilters((current) => ({ ...current, ...change }));
    setPage(0);
  }

  function goToPage(next: number) {
    setPage(next);
    // The page may be the one that just failed: read it again.
    refresh();
    // The buttons are below the list: go back to the top of the new page.
    titleRef.current?.focus();
  }

  function retryFromBanner() {
    refresh();
    // The button that had the focus disappears.
    titleRef.current?.focus();
  }

  let content: ReactNode = null;
  // The date field already says what is wrong with the range.
  if (!rangeInvalid) {
    if (data) {
      content = (
        <div
          aria-busy={loading}
          className={`transition-opacity ${loading ? "opacity-60" : ""}`}
        >
          {data.items.length > 0 ? (
            <EventTable items={data.items} />
          ) : (
            <p className={emptyList}>{filtered ? m.emptyFiltered : m.empty}</p>
          )}
          {data.totalElements > 0 && (
            <Pagination
              page={data.page}
              totalPages={data.totalPages}
              totalElements={data.totalElements}
              loading={loading}
              onChange={goToPage}
            />
          )}
        </div>
      );
    } else if (loading) {
      content = <LoadingCard label={m.loading} />;
    } else {
      content = (
        <div className={card}>
          <FormAlert message={errorMessage} />
          <button
            type="button"
            onClick={refresh}
            className={`${primaryButton} mt-5 w-full sm:w-auto`}
          >
            {d.retry}
          </button>
        </div>
      );
    }
  }

  return (
    <>
      <p className="mb-6 max-w-prose text-stone-700">{m.intro}</p>

      <FilterBar
        filters={filters}
        active={filtered}
        rangeInvalid={rangeInvalid}
        onChange={changeFilters}
      />

      <section aria-labelledby="audit-events-title" className="mt-8">
        <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
          <h2
            ref={titleRef}
            id="audit-events-title"
            tabIndex={-1}
            className={`${sectionTitle} outline-none`}
          >
            {m.eventsTitle}
          </h2>
          {data && !rangeInvalid && (
            <button
              type="button"
              disabled={loading}
              onClick={refresh}
              className={secondaryButton}
            >
              {loading ? d.refreshing : d.refresh}
            </button>
          )}
        </div>
        {data && error && !rangeInvalid && (
          <div className="mb-4">
            <FormAlert message={errorMessage} />
            <button
              type="button"
              onClick={retryFromBanner}
              className={`${secondaryButton} mt-3 w-full sm:w-auto`}
            >
              {d.retry}
            </button>
          </div>
        )}
        {content}
      </section>
    </>
  );
}

function FilterBar({
  filters,
  active,
  rangeInvalid,
  onChange,
}: {
  filters: AuditFilters;
  active: boolean;
  rangeInvalid: boolean;
  onChange: (change: Partial<AuditFilters>) => void;
}) {
  const { t, lang } = useLanguage();
  const m = t.audit;

  function reset() {
    onChange(NO_AUDIT_FILTERS);
    // The button that had the focus disappears.
    document.getElementById("audit-action")?.focus();
  }

  return (
    <section aria-labelledby="audit-filters-title" className={card}>
      <h2 id="audit-filters-title" className="sr-only">
        {m.filtersTitle}
      </h2>
      <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
        <SelectField
          id="audit-action"
          name="action"
          label={m.filterAction}
          value={filters.action}
          onChange={(action) => onChange({ action })}
        >
          <option value="">{m.allActions}</option>
          {AUDIT_ACTIONS.map((action) => (
            <option key={action} value={action}>
              {auditActionLabel(action, lang)}
            </option>
          ))}
        </SelectField>
        <SelectField
          id="audit-entity-type"
          name="entityType"
          label={m.filterEntity}
          value={filters.entityType}
          onChange={(entityType) => onChange({ entityType })}
        >
          <option value="">{m.allEntities}</option>
          {AUDIT_ENTITY_TYPES.map((entityType) => (
            <option key={entityType} value={entityType}>
              {auditEntityTypeLabel(entityType, lang)}
            </option>
          ))}
        </SelectField>
        <TextField
          id="audit-from"
          name="from"
          type="date"
          label={m.from}
          value={filters.from}
          onChange={(from) => onChange({ from })}
        />
        <TextField
          id="audit-to"
          name="to"
          type="date"
          label={m.to}
          value={filters.to}
          error={rangeInvalid ? m.rangeInvalid : undefined}
          onChange={(to) => onChange({ to })}
        />
      </div>
      {active && (
        <button
          type="button"
          onClick={reset}
          className={`${secondaryButton} mt-4 w-full sm:w-auto`}
        >
          {m.resetFilters}
        </button>
      )}
    </section>
  );
}

/**
 * One table whatever the width: below lg, CSS lays each row out as a card. The
 * explicit roles keep the table semantics that "display: grid" would remove.
 */
function EventTable({ items }: { items: AuditLogItem[] }) {
  const { t, lang } = useLanguage();
  const m = t.audit;
  const header = "px-4 py-3 text-left font-semibold";

  return (
    <table
      role="table"
      aria-labelledby="audit-events-title"
      className="w-full table-fixed text-sm max-lg:block lg:border-separate lg:border-spacing-0 lg:rounded-2xl lg:border lg:border-stone-200/90 lg:bg-surface lg:shadow-card"
    >
      <thead role="rowgroup" className="text-stone-600 max-lg:sr-only">
        <tr role="row">
          <th role="columnheader" scope="col" className={`${header} w-[19%]`}>
            {m.columnDate}
          </th>
          <th role="columnheader" scope="col" className={`${header} w-[23%]`}>
            {m.columnActor}
          </th>
          <th role="columnheader" scope="col" className={`${header} w-[20%]`}>
            {m.columnAction}
          </th>
          <th role="columnheader" scope="col" className={`${header} w-[15%]`}>
            {m.columnEntity}
          </th>
          <th role="columnheader" scope="col" className={header}>
            {m.columnDetails}
          </th>
        </tr>
      </thead>
      <tbody role="rowgroup" className="max-lg:block max-lg:space-y-3">
        {items.map((item) => (
          <tr
            key={item.id}
            role="row"
            className="max-lg:grid max-lg:gap-2.5 max-lg:rounded-2xl max-lg:border max-lg:border-stone-200/90 max-lg:bg-surface max-lg:p-4 max-lg:shadow-button"
          >
            <Cell label={m.columnDate}>
              <time dateTime={item.createdAt} className="tabular-nums">
                {formatDateTime(item.createdAt, lang)}
              </time>
            </Cell>
            <Cell label={m.columnActor}>
              <span className="mr-2">{auditActorLabel(item, lang)}</span>
              {item.actorRole && <RoleBadge role={item.actorRole} />}
            </Cell>
            {/* What happened is the title of the card. */}
            <Cell className="max-lg:order-first">
              <Badge
                tone={auditActionTone(item.action)}
                label={auditActionLabel(item.action, lang)}
              />
            </Cell>
            <Cell label={m.columnEntity}>{formatAuditEntity(item, lang)}</Cell>
            <Cell label={m.columnDetails}>{formatAuditDetails(item, lang)}</Cell>
          </tr>
        ))}
      </tbody>
    </table>
  );
}

function Cell({
  label,
  className = "",
  children,
}: {
  /** Column name, repeated in front of the value on a card. */
  label?: string;
  className?: string;
  children: ReactNode;
}) {
  return (
    <td
      role="cell"
      className={`align-top wrap-anywhere text-stone-800 max-lg:flex max-lg:gap-3 lg:border-t lg:border-stone-200 lg:px-4 lg:py-3.5 ${className}`}
    >
      {label && (
        <span aria-hidden="true" className="w-24 shrink-0 text-stone-600 lg:hidden">
          {label}
        </span>
      )}
      <div className="min-w-0">{children}</div>
    </td>
  );
}

function Pagination({
  page,
  totalPages,
  totalElements,
  loading,
  onChange,
}: {
  page: number;
  totalPages: number;
  totalElements: number;
  loading: boolean;
  onChange: (page: number) => void;
}) {
  const { t, lang } = useLanguage();
  const m = t.audit;
  const count = new Intl.NumberFormat(`${lang}-CA`).format(totalElements);
  const total = totalElements === 1 ? m.totalOne : m.totalMany;

  return (
    <nav
      aria-label={m.pagination}
      className="mt-5 flex flex-wrap items-center justify-between gap-x-6 gap-y-3"
    >
      <p role="status" className="text-sm text-stone-700 tabular-nums">
        {fill(total, { count })}
        {" · "}
        {fill(m.pageOf, { page: page + 1, total: Math.max(totalPages, 1) })}
      </p>
      <div className="flex flex-wrap gap-2 max-sm:w-full">
        <button
          type="button"
          disabled={loading || page === 0}
          onClick={() => onChange(page - 1)}
          className={`${secondaryButton} max-sm:flex-1`}
        >
          {m.previous}
        </button>
        <button
          type="button"
          disabled={loading || page + 1 >= totalPages}
          onClick={() => onChange(page + 1)}
          className={`${secondaryButton} max-sm:flex-1`}
        >
          {m.next}
        </button>
      </div>
    </nav>
  );
}
