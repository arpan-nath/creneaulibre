"use client";

import { useLanguage } from "@/i18n/LanguageProvider";
import { privacy } from "@/i18n/legal";
import { LegalDocument } from "./LegalDocument";

export function PrivacyContent() {
  const { lang } = useLanguage();
  return <LegalDocument content={privacy[lang]} />;
}
