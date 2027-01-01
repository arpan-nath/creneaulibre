"use client";

import { useLanguage } from "@/i18n/LanguageProvider";
import { noticeBox } from "../styles";

/**
 * Says that the lists on screen are about to be replaced, so that nobody takes
 * them for the current ones and adds something twice. Sticks to the top of what
 * scrolls, and lets the clicks through to what it covers.
 */
export function RefreshNotice({ active }: { active: boolean }) {
  const { t } = useLanguage();
  // The container stays in the page so that its content is announced.
  return (
    <div
      role="status"
      className="pointer-events-none sticky top-2 z-20 flex justify-center"
    >
      {active && (
        <p className={`${noticeBox} mb-4 font-semibold shadow-card`}>
          {t.dashboard.listRefreshing}
        </p>
      )}
    </div>
  );
}
