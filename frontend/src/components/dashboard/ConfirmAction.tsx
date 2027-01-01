"use client";

import {
  useEffect,
  useId,
  useLayoutEffect,
  useRef,
  useState,
  type KeyboardEvent,
} from "react";
import { useLanguage } from "@/i18n/LanguageProvider";
import { CheckboxField } from "../fields";
import { dangerButton, primaryButton, secondaryButton } from "../styles";
import { useAction } from "./shared";

interface ConfirmActionProps {
  label: string;
  /** Élément visé, ajouté au nom accessible du bouton. */
  target: string;
  question: string;
  /**
   * The question is a statement to check before confirming, for an action that
   * removes nothing.
   */
  attestation?: boolean;
  confirmLabel: string;
  pendingLabel: string;
  /** Bloque l'action, par exemple pendant celle d'un autre élément. */
  disabled?: boolean;
  /** Doit placer le focus à la fin : le bouton peut avoir disparu. */
  onConfirm: () => Promise<void>;
}

/** Bouton dont l'action n'est lancée qu'après une confirmation sur place. */
export function ConfirmAction({
  label,
  target,
  question,
  attestation = false,
  confirmLabel,
  pendingLabel,
  disabled = false,
  onConfirm,
}: ConfirmActionProps) {
  const { t } = useLanguage();
  const [open, setOpen] = useState(false);
  const [attested, setAttested] = useState(false);
  const { pending, run } = useAction();
  const questionId = useId();
  const triggerRef = useRef<HTMLButtonElement>(null);
  const confirmRef = useRef<HTMLButtonElement>(null);
  const checkboxRef = useRef<HTMLInputElement>(null);
  const restoreFocusRef = useRef(false);

  useEffect(() => {
    if (open) (checkboxRef.current ?? confirmRef.current)?.focus();
    else if (restoreFocusRef.current) triggerRef.current?.focus();
    restoreFocusRef.current = false;
  }, [open]);

  // Next garde la page montée quand on la quitte : ne pas y retrouver une
  // confirmation encore ouverte.
  useLayoutEffect(() => () => setOpen(false), []);

  function dismiss() {
    if (pending) return;
    restoreFocusRef.current = true;
    setOpen(false);
  }

  function handleKeyDown(event: KeyboardEvent<HTMLDivElement>) {
    if (event.key !== "Escape") return;
    event.preventDefault();
    dismiss();
  }

  function confirm() {
    void run(async () => {
      await onConfirm();
      setOpen(false);
    });
  }

  if (!open) {
    return (
      <button
        ref={triggerRef}
        type="button"
        disabled={disabled || pending}
        aria-label={`${label}, ${target}`}
        onClick={() => {
          setAttested(false);
          setOpen(true);
        }}
        className={`${secondaryButton} mt-3 w-full sm:w-auto`}
      >
        {label}
      </button>
    );
  }

  return (
    <div
      role="group"
      aria-labelledby={attestation ? undefined : questionId}
      aria-label={attestation ? `${label}, ${target}` : undefined}
      onKeyDown={handleKeyDown}
      className={`mt-3 rounded-xl border p-3 ${attestation ? "border-stone-300 bg-stone-50" : "border-rose-200 bg-rose-50"}`}
    >
      {attestation ? (
        <CheckboxField
          ref={checkboxRef}
          id={questionId}
          name="attestation"
          label={question}
          checked={attested}
          disabled={pending}
          onChange={setAttested}
        />
      ) : (
        <p id={questionId} className="font-medium break-words text-stone-900">
          {question}
        </p>
      )}
      <div className="mt-3 flex flex-col gap-2 sm:flex-row">
        <button
          ref={confirmRef}
          type="button"
          disabled={disabled || pending || (attestation && !attested)}
          aria-describedby={attestation ? undefined : questionId}
          onClick={confirm}
          className={attestation ? primaryButton : dangerButton}
        >
          {pending ? pendingLabel : confirmLabel}
        </button>
        <button
          type="button"
          disabled={pending}
          onClick={dismiss}
          className={secondaryButton}
        >
          {t.dashboard.back}
        </button>
      </div>
    </div>
  );
}
