"use client";

import { useLanguage } from "@/i18n/LanguageProvider";
import { ShareLink, useOrigin } from "./ShareLink";
import { listItem } from "./shared";

/** Lien d'inscription à donner aux patients de la clinique. */
export function PublicWaitlistLink({ clinicSlug }: { clinicSlug: string }) {
  const { t } = useLanguage();
  const d = t.dashboard;
  const origin = useOrigin();
  const path = `/waitlist/${encodeURIComponent(clinicSlug)}`;

  return (
    <div className={`${listItem} mb-4`}>
      <h3 className="font-semibold">{d.publicLinkTitle}</h3>
      <p className="mt-1 text-sm text-stone-700">{d.publicLinkText}</p>
      <p className="mt-2 text-sm font-medium break-all">
        {origin ?? ""}
        {path}
      </p>
      <ShareLink
        path={path}
        resolve={(base) => `${base}${path}`}
        target={d.publicLinkTitle}
        label={d.publicLinkTitle}
      />
    </div>
  );
}
