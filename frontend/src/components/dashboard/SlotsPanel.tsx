"use client";

import { useMemo, useRef, useState } from "react";
import { useLanguage } from "@/i18n/LanguageProvider";
import { ApiError, cancelSlot } from "@/lib/api";
import {
  formatAppointmentLength,
  formatCalendarDay,
  formatCompactRange,
  formatTime,
  toTorontoDay,
} from "@/lib/datetime";
import { useToday } from "@/lib/useToday";
import type { CancelSlotResponse, SlotDto, SlotStatus } from "@/types/api";
import { FormStatus } from "../fields";
import {
  infoBox,
  primaryButton,
  secondaryButton,
  sectionTitle,
} from "../styles";
import { CancelPreview } from "./CancelPreview";
import { ContextPanel, useIsDesktop } from "./ContextPanel";
import {
  Badge,
  emptyList,
  fill,
  pill,
  stack,
  useAction,
  useServiceName,
  type BadgeTone,
  type MessageKey,
  type PanelProps,
} from "./shared";
import { SlotForm } from "./SlotForm";
import { SlotOffers } from "./SlotOffers";
import { WeekPicker } from "./WeekPicker";

const STATUSES: Record<SlotStatus, { label: MessageKey; tone: BadgeTone }> = {
  BOOKED: { label: "slotBooked", tone: "neutral" },
  OPEN: { label: "slotOpen", tone: "warning" },
  CLAIMED: { label: "slotClaimed", tone: "success" },
  EXPIRED: { label: "slotExpired", tone: "muted" },
};

/** What the contextual panel shows. */
type Panel =
  /** auto: opened by itself, which only happens on desktop. */
  | { kind: "offers"; slotId: number; auto?: boolean }
  | { kind: "cancel"; slotId: number }
  | { kind: "add"; openedAt: number };

/** The same name can be typed with another case or spacing. */
const practitionerKey = (name: string) =>
  name.trim().replace(/\s+/g, " ").toLocaleLowerCase("fr-CA");

/** Slots of each day in Toronto, by ascending start. */
function groupByDay(slots: SlotDto[]): Map<string, SlotDto[]> {
  const days = new Map<string, SlotDto[]>();
  const sorted = [...slots].sort(
    (a, b) => Date.parse(a.startsAt) - Date.parse(b.startsAt),
  );
  for (const slot of sorted) {
    const day = toTorontoDay(slot.startsAt);
    if (!day) continue;
    const known = days.get(day);
    if (known) known.push(slot);
    else days.set(day, [slot]);
  }
  return days;
}

/** Today, or the first later day with a slot if today has none. */
function defaultDay(days: Map<string, SlotDto[]>, today: string): string {
  if (days.has(today)) return today;
  // The keys are in chronological order, like the slots.
  for (const day of days.keys()) if (day > today) return day;
  return today;
}

interface SlotsPanelProps extends PanelProps {
  /** False while another view of the dashboard is displayed. */
  shown: boolean;
  slots: SlotDto[];
  /** Change quand les offres affichées doivent être relues. */
  offersVersion: number;
  /** A delayed read of the dashboard is coming: no polling until then. */
  pollingPaused: boolean;
  /** The slots shown are about to be replaced, see RefreshNotice. */
  refreshing: boolean;
  /** Why the slots shown may be outdated: their last read failed. */
  refreshError: MessageKey | null;
  onRetryRefresh: () => void;
  onSaved: (slot: SlotDto) => void;
  /** Relit les listes, dont le statut a changé côté serveur. */
  onRefresh: () => void;
}

export function SlotsPanel({
  session,
  shown,
  services,
  slots,
  offersVersion,
  pollingPaused,
  refreshing,
  refreshError,
  onRetryRefresh,
  onError,
  onSaved,
  onRefresh,
}: SlotsPanelProps) {
  const { t, lang } = useLanguage();
  const d = t.dashboard;
  const serviceName = useServiceName(services);
  const desktop = useIsDesktop();
  const today = useToday();
  /** Null until a day is chosen: follows the default one. */
  const [selectedDay, setSelectedDay] = useState<string | null>(null);
  const [practitioner, setPractitioner] = useState<string | null>(null);
  /** Null: nothing chosen yet, an active offer may open by itself. */
  const [panel, setPanel] = useState<Panel | "closed" | null>(null);
  const [cancelled, setCancelled] = useState<CancelSlotResponse | null>(null);
  const [cancelError, setCancelError] = useState<MessageKey | null>(null);
  const [created, setCreated] = useState(false);
  const { pending: cancelling, run } = useAction();
  const headingRef = useRef<HTMLHeadingElement>(null);
  const triggerRef = useRef<HTMLElement | null>(null);

  const slotsByDay = useMemo(() => groupByDay(slots), [slots]);
  const practitioners = useMemo(() => {
    const names = new Map<string, string>();
    for (const { practitionerName } of slots) {
      const key = practitionerKey(practitionerName);
      if (key && !names.has(key)) names.set(key, practitionerName.trim());
    }
    return [...names]
      .map(([key, name]) => ({ key, name }))
      .sort((a, b) => a.name.localeCompare(b.name, "fr-CA"));
  }, [slots]);

  const day = selectedDay ?? defaultDay(slotsByDay, today);
  const activePractitioner = practitioners.find(
    ({ key }) => key === practitioner,
  );
  const visible = (slotsByDay.get(day) ?? []).filter(
    ({ practitionerName }) =>
      !activePractitioner ||
      practitionerKey(practitionerName) === activePractitioner.key,
  );

  // On desktop, there is room to show the active offer without being asked. It
  // then stays there, to see it being claimed.
  if (panel === null && desktop) {
    const offering = visible.find(({ status }) => status === "OPEN");
    if (offering) setPanel({ kind: "offers", slotId: offering.id, auto: true });
  }

  /** An automatic panel never becomes a drawer over the page. */
  const active =
    panel === null ||
    panel === "closed" ||
    (panel.kind === "offers" && panel.auto && !desktop)
      ? null
      : panel;
  const panelSlot =
    active && active.kind !== "add"
      ? slots.find(({ id }) => id === active.slotId)
      : undefined;
  const open = active?.kind === "add" || panelSlot !== undefined;

  const describe = (slot: SlotDto) =>
    [
      serviceName(slot.serviceId),
      slot.practitionerName,
      formatCompactRange(slot.startsAt, slot.endsAt, lang),
    ].join(", ");

  function offersMessage(count: number): string {
    if (count === 0) return d.offersNone;
    return fill(count === 1 ? d.offersOne : d.offersMany, { count });
  }

  function openPanel(next: Panel, trigger: HTMLElement) {
    // The result of a cancellation is shown in its own panel.
    if (cancelling) return;
    triggerRef.current = trigger;
    // The day must not move under an open panel.
    setSelectedDay(day);
    setPanel(next);
    setCancelled(null);
    setCancelError(null);
    setCreated(false);
  }

  function closePanel() {
    setPanel("closed");
    setCancelled(null);
    setCancelError(null);
    // The button that opened the panel may be gone, e.g. after a cancellation.
    const trigger = triggerRef.current;
    (trigger?.isConnected ? trigger : headingRef.current)?.focus();
  }

  function selectDay(next: string) {
    setSelectedDay(next);
    setCreated(false);
    // The form follows the day; the other panels are about a slot of this one.
    if (next === day || active?.kind === "add" || cancelling) return;
    setPanel(null);
    setCancelled(null);
    setCancelError(null);
  }

  function cancel(slot: SlotDto) {
    void run(async () => {
      setCancelError(null);
      try {
        const result = await cancelSlot(session.clinicId, slot.id);
        onSaved(result.slot);
        setCancelled(result);
        setPanel({ kind: "offers", slotId: slot.id });
        // Les patients prévenus sont passés de WAITING à NOTIFIED.
        onRefresh();
      } catch (error) {
        const message = onError(error);
        if (
          error instanceof ApiError &&
          (error.status === 404 || error.status === 409)
        ) {
          setCancelError("cancelConflict");
          onRefresh();
        } else {
          setCancelError(
            message === "errorUncertain"
              ? "cancelUncertain"
              : message === "errorBusyUncertain"
                ? "cancelBusy"
                : message,
          );
        }
      }
    });
  }

  function handleCreated(slot: SlotDto) {
    onSaved(slot);
    setSelectedDay(toTorontoDay(slot.startsAt) || day);
    // The new slot must be visible, whatever the filter.
    setPractitioner((current) =>
      current === practitionerKey(slot.practitionerName) ? current : null,
    );
    setCreated(true);
    // Another panel may have been opened in the meantime.
    setPanel((current) =>
      current !== null && current !== "closed" && current.kind === "add"
        ? "closed"
        : current,
    );
    headingRef.current?.focus();
  }

  function panelTitle(): string {
    if (active?.kind === "add") return d.newSlotTitle;
    if (active?.kind === "cancel") return d.cancelTitle;
    return panelSlot?.status === "OPEN" ? d.offerActive : d.offersPast;
  }

  return (
    <div
      className={`grid items-start gap-6 ${
        open && desktop
          ? "lg:grid-cols-[minmax(0,1fr)_20rem] xl:grid-cols-[minmax(0,1fr)_23rem]"
          : ""
      }`}
    >
      <section aria-labelledby="schedule-day" className={`min-w-0 ${stack}`}>
        <div className="flex flex-wrap items-center justify-between gap-3">
          <h2
            ref={headingRef}
            id="schedule-day"
            tabIndex={-1}
            className={`${sectionTitle} outline-none`}
          >
            {formatCalendarDay(day, lang, day.slice(0, 4) !== today.slice(0, 4))}
          </h2>
          <button
            type="button"
            aria-expanded={active?.kind === "add"}
            disabled={cancelling}
            onClick={(event) =>
              openPanel(
                { kind: "add", openedAt: Date.now() },
                event.currentTarget,
              )
            }
            className={primaryButton}
          >
            <svg
              aria-hidden="true"
              viewBox="0 0 24 24"
              className="size-4.5"
              fill="none"
              stroke="currentColor"
              strokeWidth="2.5"
              strokeLinecap="round"
            >
              <path d="M12 5v14M5 12h14" />
            </svg>
            {d.addSlot}
          </button>
        </div>

        <WeekPicker
          day={day}
          today={today}
          slotsByDay={slotsByDay}
          onSelect={selectDay}
        />

        {practitioners.length > 0 && (
          <div
            role="group"
            aria-label={d.practitionerFilter}
            className="flex flex-wrap gap-2"
          >
            {[{ key: null, name: d.filterAll }, ...practitioners].map(
              ({ key, name }) => (
                <button
                  key={key ?? ""}
                  type="button"
                  aria-pressed={key === (activePractitioner?.key ?? null)}
                  onClick={() => setPractitioner(key)}
                  className={pill}
                >
                  {name}
                </button>
              ),
            )}
          </div>
        )}

        <FormStatus message={created && d.slotAdded} />

        {visible.length === 0 ? (
          <div className={emptyList}>
            <p>
              {slots.length === 0
                ? d.slotsEmpty
                : activePractitioner
                  ? fill(d.dayEmptyFilter, { name: activePractitioner.name })
                  : d.dayEmpty}
            </p>
            {slots.length === 0 && (
              <p className="mt-1 text-sm">{d.slotsEmptyHint}</p>
            )}
            {activePractitioner && (
              <button
                type="button"
                onClick={() => setPractitioner(null)}
                className={`${secondaryButton} mt-4`}
              >
                {d.practitionerReset}
              </button>
            )}
          </div>
        ) : (
          <ul className="divide-y divide-stone-200 overflow-hidden rounded-2xl border border-stone-200/90 bg-surface shadow-card">
            {visible.map((slot) => {
              const { label, tone } = STATUSES[slot.status];
              const booked = slot.status === "BOOKED";
              const expanded = panelSlot?.id === slot.id;
              return (
                <li
                  key={slot.id}
                  className={`flex flex-wrap items-center gap-x-3 gap-y-2 px-3 py-3 sm:gap-x-4 sm:px-4 ${
                    slot.status === "OPEN"
                      ? "bg-amber-50"
                      : expanded
                        ? "bg-stone-100"
                        : ""
                  }`}
                >
                  <div className="w-17 shrink-0 sm:w-20 tabular-nums">
                    <p className="font-bold">
                      {formatTime(slot.startsAt, lang)}
                    </p>
                    <p className="text-sm text-stone-600">
                      {formatAppointmentLength(slot.startsAt, slot.endsAt)}
                    </p>
                  </div>
                  <div className="min-w-0 flex-[1_1_7rem] sm:basis-36">
                    <p className="font-semibold break-words">
                      {serviceName(slot.serviceId)}
                    </p>
                    <p className="text-sm break-words text-stone-600">
                      {slot.practitionerName}
                    </p>
                  </div>
                  <div className="ml-auto flex flex-wrap items-center justify-end gap-2">
                    {!booked && <Badge tone={tone} label={d[label]} />}
                    <button
                      type="button"
                      disabled={cancelling}
                      aria-expanded={expanded}
                      aria-label={`${booked ? d.cancelShort : d.viewOffers}, ${describe(slot)}`}
                      onClick={(event) =>
                        openPanel(
                          { kind: booked ? "cancel" : "offers", slotId: slot.id },
                          event.currentTarget,
                        )
                      }
                      className={secondaryButton}
                    >
                      {booked ? d.cancelShort : d.viewOffers}
                    </button>
                  </div>
                </li>
              );
            })}
          </ul>
        )}

        {slots.length > 0 && <p className={infoBox}>{d.cascadeNote}</p>}
      </section>

      {active && open && (
        <ContextPanel
          title={panelTitle()}
          desktop={desktop}
          shown={shown}
          focusKey={
            active.kind === "add"
              ? "add"
              : active.kind === "offers" && active.auto
                ? null
                : `${active.kind}-${active.slotId}`
          }
          busy={cancelling}
          refreshing={refreshing}
          refreshError={refreshError}
          onRetryRefresh={onRetryRefresh}
          onClose={closePanel}
        >
          {active.kind === "add" && (
            <SlotForm
              session={session}
              services={services}
              day={day}
              openedAt={active.openedAt}
              practitioners={practitioners.map(({ name }) => name)}
              onError={onError}
              onSaved={handleCreated}
            />
          )}
          {active.kind === "cancel" && panelSlot && (
            <CancelPreview
              key={panelSlot.id}
              session={session}
              slot={panelSlot}
              serviceName={serviceName(panelSlot.serviceId)}
              pending={cancelling}
              error={cancelError}
              onError={onError}
              onConfirm={() => cancel(panelSlot)}
              onKeep={closePanel}
            />
          )}
          {active.kind === "offers" && panelSlot && (
            <div className={stack}>
              <FormStatus
                message={
                  cancelled?.slot.id === panelSlot.id && (
                    <>
                      {fill(d.cancelDone, {
                        details: describe(cancelled.slot),
                      })}{" "}
                      <strong>{offersMessage(cancelled.offersSent)}</strong>
                    </>
                  )
                }
              />
              <SlotOffers
                key={panelSlot.id}
                session={session}
                slot={panelSlot}
                serviceName={serviceName(panelSlot.serviceId)}
                version={offersVersion}
                paused={pollingPaused}
                onError={onError}
              />
            </div>
          )}
        </ContextPanel>
      )}
    </div>
  );
}
