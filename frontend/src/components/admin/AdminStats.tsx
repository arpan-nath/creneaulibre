"use client";

import { useLanguage } from "@/i18n/LanguageProvider";
import { RequireSession } from "../RequireSession";
import { pageShell } from "../styles";
import { AdminStatsPanel } from "./AdminStatsPanel";

export function AdminStats() {
  const { t } = useLanguage();
  return (
    <RequireSession loadingLabel={t.adminStats.loading}>
      {({ session, epoch }) => (
        <div className={pageShell}>
          {/* The key drops the figures read by the previous account. */}
          <AdminStatsPanel
            key={`${session.clinicId}-${session.email}`}
            epoch={epoch}
          />
        </div>
      )}
    </RequireSession>
  );
}
