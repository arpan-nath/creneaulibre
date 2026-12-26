"use client";

import { useLanguage } from "@/i18n/LanguageProvider";
import { SubPageHeader } from "../dashboard/DashboardNav";
import { RequireSession } from "../RequireSession";
import { pageShell } from "../styles";
import { AuditLogPanel } from "./AuditLogPanel";

export function AuditLog() {
  const { t } = useLanguage();
  return (
    <RequireSession loadingLabel={t.audit.loading}>
      {({ session, epoch }) => (
        <div className={pageShell}>
          <SubPageHeader page="audit" title={t.audit.title} session={session} />
          {/* The key drops the events of the previous account. */}
          <AuditLogPanel
            key={`${session.clinicId}-${session.email}`}
            role={session.role}
            epoch={epoch}
          />
        </div>
      )}
    </RequireSession>
  );
}
