"use client";

import { useLanguage } from "@/i18n/LanguageProvider";
import { MAIN_ID } from "./PageMain";

/** First stop of the keyboard, only visible while focused. */
export function SkipLink() {
  const { t } = useLanguage();
  return (
    <a
      href={`#${MAIN_ID}`}
      className="sr-only rounded-xl bg-brand font-semibold text-white focus:not-sr-only focus:fixed focus:top-3 focus:left-3 focus:z-50 focus:px-5 focus:py-3 print:hidden"
    >
      {t.header.skip}
    </a>
  );
}
