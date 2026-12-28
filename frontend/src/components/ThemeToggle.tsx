"use client";

import { useSyncExternalStore } from "react";
import { useLanguage } from "@/i18n/LanguageProvider";
import {
  getServerTheme,
  getTheme,
  setTheme,
  subscribeTheme,
  THEMES,
} from "@/lib/theme";
import { segmentItem, segmentTrack } from "./styles";

/** Automatic, light or dark appearance. */
export function ThemeToggle() {
  const { t } = useLanguage();
  const theme = useSyncExternalStore(subscribeTheme, getTheme, getServerTheme);

  return (
    <div
      role="group"
      aria-label={t.theme.label}
      className={`${segmentTrack} inline-flex max-w-full flex-wrap`}
    >
      {THEMES.map((value) => (
        <button
          key={value}
          type="button"
          aria-pressed={theme === value}
          onClick={() => setTheme(value)}
          className={`${segmentItem} px-3.5 text-sm aria-pressed:bg-surface aria-pressed:text-teal-800 aria-pressed:shadow-button`}
        >
          {t.theme[value]}
        </button>
      ))}
    </div>
  );
}
