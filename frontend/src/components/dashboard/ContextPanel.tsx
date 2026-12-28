"use client";

import {
  useEffect,
  useId,
  useLayoutEffect,
  useRef,
  useSyncExternalStore,
  type KeyboardEvent,
  type ReactNode,
} from "react";
import { useLanguage } from "@/i18n/LanguageProvider";
import { secondaryButton, sectionTitle } from "../styles";

/** The `lg` breakpoint, from which the sidebar replaces the bottom bar. */
const DESKTOP = "(min-width: 64rem)";

function subscribe(onChange: () => void) {
  if (typeof window.matchMedia !== "function") return () => {};
  const query = window.matchMedia(DESKTOP);
  query.addEventListener("change", onChange);
  return () => query.removeEventListener("change", onChange);
}

export function useIsDesktop(): boolean {
  return useSyncExternalStore(
    subscribe,
    () =>
      typeof window.matchMedia !== "function" ||
      window.matchMedia(DESKTOP).matches,
    () => true,
  );
}

interface ContextPanelProps {
  title: string;
  /** False on a small screen, where the panel is a modal drawer. */
  desktop: boolean;
  /** False while the view that contains it is hidden. */
  shown: boolean;
  /** The panel takes the focus when this changes. Null: leave it alone. */
  focusKey: string | null;
  /** An action is running: its result must be seen before closing. */
  busy?: boolean;
  /** Must give the focus back. */
  onClose: () => void;
  children: ReactNode;
}

/**
 * Details next to the schedule: a column on desktop, a drawer on a phone. Both
 * share the same elements, so that resizing keeps what was typed inside.
 */
export function ContextPanel({
  title,
  desktop,
  shown,
  focusKey,
  busy = false,
  onClose,
  children,
}: ContextPanelProps) {
  const { t } = useLanguage();
  const titleId = useId();
  const panelRef = useRef<HTMLDivElement>(null);
  const modal = !desktop;
  const locked = modal && shown;

  useEffect(() => {
    const panel = panelRef.current;
    if (focusKey === null || !panel) return;
    // The same element may show other content, scrolled down until now.
    panel.scrollTop = 0;
    panel.focus();
  }, [focusKey]);

  // A modal must hold the focus, even when it comes from resizing a column.
  useEffect(() => {
    const panel = panelRef.current;
    if (locked && !panel?.contains(document.activeElement)) panel?.focus();
  }, [locked]);

  // The page behind must not scroll. The cleanup covers every way out: closing,
  // changing view, resizing, and Next hiding the dashboard after leaving it.
  useLayoutEffect(() => {
    if (!locked) return;
    const { style } = document.body;
    const previous = style.overflow;
    style.overflow = "hidden";
    return () => {
      style.overflow = previous;
    };
  }, [locked]);

  function close() {
    if (!busy) onClose();
  }

  function handleKeyDown(event: KeyboardEvent<HTMLDivElement>) {
    if (!modal) return;
    if (event.key === "Escape") {
      event.preventDefault();
      close();
      return;
    }
    if (event.key !== "Tab") return;
    // Keeps the focus inside the dialog.
    const targets = event.currentTarget.querySelectorAll<HTMLElement>(
      ":is(a[href], button, input, select, textarea):not(:disabled)",
    );
    const first = targets[0];
    const last = targets[targets.length - 1];
    const active = document.activeElement;
    if (!first) event.preventDefault();
    else if (
      event.shiftKey &&
      (active === first || active === event.currentTarget)
    ) {
      event.preventDefault();
      last.focus();
    } else if (!event.shiftKey && active === last) {
      event.preventDefault();
      first.focus();
    }
  }

  return (
    <div
      className={
        modal
          ? "fixed inset-0 z-40 flex flex-col justify-end"
          : "sticky top-6 min-w-0"
      }
    >
      {modal && (
        <div
          data-testid="panel-backdrop"
          aria-hidden="true"
          onClick={close}
          className="absolute inset-0 touch-none bg-stone-950/40"
        />
      )}
      <div
        ref={panelRef}
        role={modal ? "dialog" : "region"}
        aria-modal={modal || undefined}
        aria-labelledby={titleId}
        tabIndex={-1}
        onKeyDown={handleKeyDown}
        className={`overflow-y-auto overscroll-contain bg-white shadow-lifted outline-none ${
          modal
            ? "relative max-h-[88dvh] rounded-t-2xl px-4 pt-4 pb-[calc(1rem+env(safe-area-inset-bottom))]"
            : "max-h-[calc(100dvh-3rem)] rounded-2xl border border-stone-300 p-5"
        }`}
      >
        <div className="mb-4 flex items-center justify-between gap-3">
          <h2 id={titleId} className={sectionTitle}>
            {title}
          </h2>
          <button
            type="button"
            disabled={busy}
            onClick={close}
            className={`${secondaryButton} shrink-0`}
          >
            {t.dashboard.panelClose}
          </button>
        </div>
        {children}
      </div>
    </div>
  );
}
