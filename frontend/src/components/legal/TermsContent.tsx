"use client";

import { useLanguage } from "@/i18n/LanguageProvider";
import { terms } from "@/i18n/legal";
import { LegalDocument } from "./LegalDocument";

export function TermsContent() {
  const { lang } = useLanguage();
  return <LegalDocument content={terms[lang]} />;
}
