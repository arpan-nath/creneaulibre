"use client";

import Link from "next/link";
import { LANGS } from "@/i18n/dictionaries";
import { useLanguage } from "@/i18n/LanguageProvider";

export function Header() {
  const { lang, setLang, t } = useLanguage();

  return (
    <header className="border-b border-stone-200 bg-white">
      <div className="mx-auto flex max-w-5xl items-center justify-between gap-3 px-4 py-3">
        <Link
          href="/"
          aria-label={t.header.home}
          className="py-2 text-lg font-bold tracking-tight text-stone-900"
        >
          Créneau<span className="text-teal-700">Libre</span>
        </Link>
        <div className="flex items-center gap-4">
          <Link
            href="/login"
            className="hidden py-2 text-sm font-medium text-stone-700 hover:text-teal-800 sm:block"
          >
            {t.header.login}
          </Link>
          <div
            role="group"
            aria-label={t.header.language}
            className="flex rounded-lg bg-stone-100 p-1"
          >
            {LANGS.map((code) => (
              <button
                key={code}
                type="button"
                lang={code}
                aria-label={code === "fr" ? "FR, français" : "EN, English"}
                aria-pressed={lang === code}
                onClick={() => setLang(code)}
                className="min-h-9 min-w-11 rounded-md text-sm font-semibold text-stone-600 hover:text-stone-900 aria-pressed:bg-white aria-pressed:text-teal-800 aria-pressed:shadow-sm"
              >
                {code.toUpperCase()}
              </button>
            ))}
          </div>
        </div>
      </div>
    </header>
  );
}
