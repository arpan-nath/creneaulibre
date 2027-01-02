"use client";

import { PageMain } from "@/components/PageMain";
import { narrowShell, primaryButton } from "@/components/styles";
import { useLanguage } from "@/i18n/LanguageProvider";

/**
 * Any page that crashes, in place of its layout: no header, since a patient must
 * not get the links of the clinics. The error is never shown: its message could
 * quote personal data.
 */
export default function PageError({
  retry,
}: {
  error: unknown;
  retry: () => void;
}) {
  const e = useLanguage().t.pageError;
  return (
    <PageMain>
      <div className={`${narrowShell} text-center`}>
        <div role="alert">
          <h1 className="text-3xl font-bold tracking-tight text-balance">
            {e.title}
          </h1>
          <p className="mt-3 text-stone-700">{e.text}</p>
        </div>
        <button
          type="button"
          onClick={() => retry()}
          className={`${primaryButton} mt-8 w-full sm:w-auto`}
        >
          {e.retry}
        </button>
      </div>
    </PageMain>
  );
}
