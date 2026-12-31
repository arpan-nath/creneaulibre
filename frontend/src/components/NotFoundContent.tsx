"use client";

import Link from "next/link";
import { useEffect } from "react";
import { useLanguage } from "@/i18n/LanguageProvider";
import { showNotFound } from "@/lib/notFoundPage";
import { narrowShell, primaryButton } from "./styles";

export function NotFoundContent() {
  const { t } = useLanguage();
  const n = t.notFound;
  useEffect(showNotFound, []);
  return (
    <div className={`${narrowShell} text-center`}>
      <p className="font-semibold text-teal-800">404</p>
      <h1 className="mt-2 text-3xl font-bold tracking-tight text-balance">
        {n.title}
      </h1>
      <p className="mt-3 text-stone-700">{n.text}</p>
      <Link href="/" className={`${primaryButton} mt-8 w-full sm:w-auto`}>
        {n.home}
      </Link>
      <p className="mt-6 text-sm text-stone-600">{n.patient}</p>
    </div>
  );
}
