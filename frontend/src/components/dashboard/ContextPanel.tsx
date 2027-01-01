"use client";

import {
  useEffect,
  useEffectEvent,
  useId,
  useLayoutEffect,
  useRef,
  useSyncExternalStore,
  type ReactNode,
} from "react";
import { useLanguage } from "@/i18n/LanguageProvider";
import { FormAlert } from "../fields";
import { secondaryButton, sectionTitle } from "../styles";
import { RefreshNotice } from "./RefreshNotice";
import type { MessageKey } from "./shared";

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
  /** The lists are about to be replaced. */
  refreshing: boolean;
  /** Set when the last read of the lists failed. */
  refreshError: MessageKey | null;
  onRetryRefresh: () => void;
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
  refreshing,
  refreshError,
  onRetryRefresh,
  onClose,
  children,
}: ContextPanelProps) {
  const { t } = useLanguage();
  const titleId = useId();
  const panelRef = useRef<HTMLDivElement>(null);
  const modal = !desktop;
  const locked = modal && shown;
  /** While a new read is coming, the notice is shown instead. */
  const shownError = refreshing ? null : refreshError;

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

  const handleKeyDown = useEffectEvent((event: KeyboardEvent) => {
    const panel = panelRef.current;
    if (!panel || event.defaultPrevented) return;
    if (event.key === "Escape") {
      event.preventDefault();
      close();
      return;
    }
    if (event.key !== "Tab") return;
    // Keeps the focus inside the dialog, or brings it back.
    const targets = panel.querySelectorAll<HTMLElement>(
      ":is(a[href], button, input, select, textarea):not(:disabled)",
    );
    const first = targets[0];
    const last = targets[targets.length - 1];
    const active = document.activeElement;
    const outside = !panel.contains(active);
    if (!first) {
      event.preventDefault();
      panel.focus();
    } else if (
      event.shiftKey &&
      (outside || active === first || active === panel)
    ) {
      event.preventDefault();
      last.focus();
    } else if (!event.shiftKey && (outside || active === last)) {
      event.preventDefault();
      first.focus();
    }
  });

  useEffect(() => {
    const panel = panelRef.current;
    if (!locked || !panel) return;
    // On the document: the keys must work even if the focus was lost.
    const onKeyDown = (event: KeyboardEvent) => handleKeyDown(event);
    document.addEventListener("keydown", onKeyDown);
    // Removing or disabling the focused element drops the focus silently.
    const observer = new MutationObserver(() => {
      const active = document.activeElement;
      if (
        !active ||
        active === document.body ||
        (panel.contains(active) && active.matches(":disabled"))
      ) {
        panel.focus({ preventScroll: true });
      }
    });
    observer.observe(panel, {
      childList: true,
      subtree: true,
      attributeFilter: ["disabled"],
    });
    return () => {
      document.removeEventListener("keydown", onKeyDown);
      observer.disconnect();
    };
  }, [locked]);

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
          className="absolute inset-0 touch-none bg-black/50"
        />
      )}
      <div
        ref={panelRef}
        role={modal ? "dialog" : "region"}
        aria-modal={modal || undefined}
        aria-labelledby={titleId}
        tabIndex={-1}
        className={`overflow-y-auto overscroll-contain bg-surface shadow-lifted outline-none ${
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
        {/* A drawer hides the notice and the error of the page. Both stick to
            the top, as the drawer may be scrolled down to the end of a form. */}
        {modal && (
          <>
            <RefreshNotice active={refreshing} />
            <div className={`sticky top-2 z-20 ${shownError ? "mb-4" : ""}`}>
              <FormAlert
                message={
                  shownError && (
                    <span className="flex flex-wrap items-center justify-between gap-3">
                      <span className="min-w-0 flex-[1_1_12rem]">
                        {t.dashboard[shownError]}
                      </span>
                      <button
                        type="button"
                        onClick={onRetryRefresh}
                        className={secondaryButton}
                      >
                        {t.dashboard.retry}
                      </button>
                    </span>
                  )
                }
              />
            </div>
          </>
        )}
        {children}
      </div>
    </div>
  );
}
