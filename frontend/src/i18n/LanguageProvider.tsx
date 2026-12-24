"use client";

import {
  createContext,
  useContext,
  useEffect,
  useSyncExternalStore,
  type ReactNode,
} from "react";
import {
  DEFAULT_LANG,
  dictionaries,
  type Dictionary,
  type Lang,
} from "./dictionaries";

const STORAGE_KEY = "creneaulibre.lang";

const listeners = new Set<() => void>();
/** Choix de la page courante, conservé même si localStorage est bloqué. */
let selected: Lang | null = null;

function readStoredLang(): Lang {
  try {
    const stored = localStorage.getItem(STORAGE_KEY);
    return stored === "fr" || stored === "en" ? stored : DEFAULT_LANG;
  } catch {
    return DEFAULT_LANG;
  }
}

function getSnapshot(): Lang {
  return (selected ??= readStoredLang());
}

function getServerSnapshot(): Lang {
  return DEFAULT_LANG;
}

function notify() {
  listeners.forEach((listener) => listener());
}

function handleStorage(event: StorageEvent) {
  // key === null : localStorage.clear() depuis un autre onglet.
  if (event.key !== STORAGE_KEY && event.key !== null) return;
  selected = null;
  notify();
}

function subscribe(listener: () => void) {
  if (listeners.size === 0) window.addEventListener("storage", handleStorage);
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
    if (listeners.size === 0) {
      window.removeEventListener("storage", handleStorage);
    }
  };
}

function setLang(lang: Lang) {
  selected = lang;
  try {
    localStorage.setItem(STORAGE_KEY, lang);
  } catch {
    // Stockage bloqué : le choix vaut pour la page courante seulement.
  }
  notify();
}

interface LanguageContextValue {
  lang: Lang;
  setLang: (lang: Lang) => void;
  t: Dictionary;
}

const LanguageContext = createContext<LanguageContextValue | null>(null);

export function LanguageProvider({ children }: { children: ReactNode }) {
  const lang = useSyncExternalStore(subscribe, getSnapshot, getServerSnapshot);

  useEffect(() => {
    document.documentElement.lang = lang;
  }, [lang]);

  return (
    <LanguageContext value={{ lang, setLang, t: dictionaries[lang] }}>
      {children}
    </LanguageContext>
  );
}

export function useLanguage(): LanguageContextValue {
  const value = useContext(LanguageContext);
  if (!value) {
    throw new Error("useLanguage must be used within a LanguageProvider");
  }
  return value;
}
