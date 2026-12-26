"use client";

import Link from "next/link";
import { LANGS } from "@/i18n/dictionaries";
import { useLanguage } from "@/i18n/LanguageProvider";
import { useSession } from "@/lib/session";

export function Header() {
  const { lang, setLang, t } = useLanguage();
  const signedIn = useSession().status === "authenticated";

  return (
    <header className="border-b border-stone-200/90 bg-white print:hidden">
      <div className="mx-auto flex max-w-6xl items-center justify-between gap-2 px-4 py-2.5 sm:gap-3 sm:px-6">
        <Link
          href="/"
          aria-label={t.header.home}
          className="flex min-h-11 shrink-0 items-center gap-2 rounded-lg text-base font-bold tracking-tight text-stone-900 sm:text-lg"
        >
          <svg
            aria-hidden="true"
            viewBox="0 0 32 32"
            className="hidden size-7 sm:block"
          >
            <rect width="32" height="32" rx="8" className="fill-teal-800" />
            <path
              d="m9 16.5 5 5 9-11"
              fill="none"
              stroke="#fff"
              strokeWidth="3.5"
              strokeLinecap="round"
              strokeLinejoin="round"
            />
          </svg>
          <span>
            Créneau<span className="text-teal-700">Libre</span>
          </span>
        </Link>
        <div className="flex min-w-0 items-center gap-2 sm:gap-4">
          <Link
            href={signedIn ? "/dashboard" : "/login"}
            className="inline-flex min-h-11 min-w-0 items-center rounded-lg px-1 text-center text-xs font-semibold text-stone-700 hover:text-teal-800 sm:text-sm"
          >
            {signedIn ? t.header.dashboard : t.header.login}
          </Link>
          <div
            role="group"
            aria-label={t.header.language}
            className="flex shrink-0 rounded-xl bg-stone-100 p-0.5"
          >
            {LANGS.map((code) => (
              <button
                key={code}
                type="button"
                lang={code}
                aria-label={code === "fr" ? "FR, français" : "EN, English"}
                aria-pressed={lang === code}
                onClick={() => setLang(code)}
                className="min-h-11 min-w-11 rounded-[0.625rem] text-sm font-semibold text-stone-600 transition-colors hover:text-stone-900 aria-pressed:bg-white aria-pressed:text-teal-800 aria-pressed:shadow-button"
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
