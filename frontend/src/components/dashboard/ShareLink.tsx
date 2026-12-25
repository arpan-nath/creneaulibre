"use client";

import { useEffect, useId, useState, useSyncExternalStore } from "react";
import { useLanguage } from "@/i18n/LanguageProvider";
import { secondaryButton } from "../styles";

const subscribeToNothing = () => () => {};

/** Origine de la page, null au rendu serveur et pendant l'hydratation. */
export function useOrigin(): string | null {
  return useSyncExternalStore(
    subscribeToNothing,
    () => window.location.origin,
    () => null,
  );
}

const COPIED_MS = 4_000;

type CopyState = "idle" | "copied" | { failedLink: string };

interface ShareLinkProps {
  /** Chemin du lien, utilisé tant que l'origine n'est pas connue. */
  path: string;
  /** Lien absolu à copier et à ouvrir. */
  resolve: (origin: string) => string;
  /** Distingue les boutons de ce lien pour les lecteurs d'écran. */
  target: string;
  /** Étiquette du champ affiché si la copie échoue. */
  label: string;
}

/** Boutons pour copier et ouvrir un lien public. */
export function ShareLink({ path, resolve, target, label }: ShareLinkProps) {
  const { t } = useLanguage();
  const d = t.dashboard;
  const linkId = useId();
  const origin = useOrigin();
  const [copy, setCopy] = useState<CopyState>("idle");

  useEffect(() => {
    if (copy !== "copied") return;
    const timer = setTimeout(() => setCopy("idle"), COPIED_MS);
    return () => clearTimeout(timer);
  }, [copy]);

  async function copyLink() {
    const link = resolve(window.location.origin);
    // Vide l'annonce pour qu'une seconde copie soit annoncée elle aussi.
    setCopy("idle");
    try {
      // navigator.clipboard est absent hors HTTPS : l'accès lève une exception.
      await navigator.clipboard.writeText(link);
      setCopy("copied");
    } catch {
      setCopy({ failedLink: link });
    }
  }

  return (
    <>
      <div className="mt-3 flex flex-col gap-2 sm:flex-row sm:flex-wrap sm:items-center">
        <button
          type="button"
          aria-label={`${d.copyLink}, ${target}`}
          onClick={copyLink}
          className={secondaryButton}
        >
          {d.copyLink}
        </button>
        <a
          href={origin ? resolve(origin) : path}
          target="_blank"
          rel="noopener noreferrer"
          aria-label={`${d.openLink}, ${target} (${d.newTab})`}
          className={secondaryButton}
        >
          {d.openLink}
          <span aria-hidden="true" className="ml-1.5">
            ↗
          </span>
        </a>
        <p role="status" className="text-sm font-semibold text-emerald-800">
          {copy === "copied" && d.copied}
        </p>
      </div>
      <div role="alert">
        {typeof copy === "object" && (
          <p className="mt-3 text-sm text-red-800">{d.copyFailed}</p>
        )}
      </div>
      {typeof copy === "object" && (
        <>
          <label htmlFor={linkId} className="mt-2 block text-sm font-medium">
            {label}
          </label>
          <textarea
            id={linkId}
            readOnly
            rows={5}
            value={copy.failedLink}
            onFocus={(event) => event.currentTarget.select()}
            className="mt-1 block w-full min-w-0 resize-none rounded-lg border border-stone-500 bg-white p-2 text-base break-all"
          />
        </>
      )}
    </>
  );
}
