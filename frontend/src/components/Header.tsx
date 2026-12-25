"use client";

import Link from "next/link";
import { LANGS } from "@/i18n/dictionaries";
import { useLanguage } from "@/i18n/LanguageProvider";
import { useSession } from "@/lib/session";

export function Header() {
  const { lang, setLang, t } = useLanguage();
  const signedIn = useSession().status === "authenticated";

  return (
    <header className="border-b border-stone-200 bg-white">
      <div className="mx-auto flex max-w-5xl items-center justify-between gap-2 px-4 py-3 sm:gap-3">
        <Link
          href="/"
          aria-label={t.header.home}
          className="shrink-0 py-2 text-base font-bold tracking-tight text-stone-900 sm:text-lg"
        >
          Créneau<span className="text-teal-700">Libre</span>
        </Link>
        <div className="flex min-w-0 items-center gap-2 sm:gap-4">
          <Link
            href={signedIn ? "/dashboard" : "/login"}
            className="inline-flex min-h-11 min-w-0 items-center text-center text-xs font-medium text-stone-700 hover:text-teal-800 sm:text-sm"
          >
            {signedIn ? t.header.dashboard : t.header.login}
          </Link>
          <div
            role="group"
            aria-label={t.header.language}
            className="flex shrink-0 rounded-lg bg-stone-100 p-1"
          >
            {LANGS.map((code) => (
              <button
                key={code}
                type="button"
                lang={code}
                aria-label={code === "fr" ? "FR, français" : "EN, English"}
                aria-pressed={lang === code}
                onClick={() => setLang(code)}
                className="min-h-11 min-w-11 rounded-md text-sm font-semibold text-stone-600 hover:text-stone-900 aria-pressed:bg-white aria-pressed:text-teal-800 aria-pressed:shadow-sm"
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
