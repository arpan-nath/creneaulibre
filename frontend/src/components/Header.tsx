"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { Suspense } from "react";
import { LANGS } from "@/i18n/dictionaries";
import { useLanguage } from "@/i18n/LanguageProvider";
import { useSession } from "@/lib/session";
import { usePatientClinicName } from "./PatientClinicProvider";

/** No link on purpose: nothing should lead a patient away from the page. */
export function PatientHeader() {
  const clinicName = usePatientClinicName();

  return (
    <header className="border-b border-stone-200 bg-white print:hidden">
      <div className="mx-auto flex min-h-16 max-w-6xl items-center justify-between gap-3 py-2 pr-3 pl-5 sm:px-6">
        {clinicName ? (
          <p className="min-w-0 text-[0.9375rem] leading-tight font-semibold break-words text-stone-900">
            {clinicName}
          </p>
        ) : (
          <p className="text-[0.9375rem] font-semibold tracking-tight text-stone-600">
            CréneauLibre
          </p>
        )}
        <LanguageToggle />
      </div>
    </header>
  );
}

export function SiteHeader() {
  return (
    // The path is unknown while prerendering the routes with parameters.
    <Suspense fallback={<SiteHeaderBar />}>
      <RoutedSiteHeader />
    </Suspense>
  );
}

function RoutedSiteHeader() {
  return <SiteHeaderBar wide={usePathname()?.startsWith("/dashboard")} />;
}

/** `wide` lines the brand up with the sidebar of the dashboard. */
function SiteHeaderBar({ wide = false }: { wide?: boolean }) {
  const { t } = useLanguage();
  const signedIn = useSession().status === "authenticated";

  return (
    <header className="border-b border-stone-200/90 bg-white print:hidden">
      <div
        className={`mx-auto flex max-w-6xl items-center justify-between gap-2 px-4 py-2.5 sm:gap-3 sm:px-6 ${wide ? "lg:max-w-none" : ""}`}
      >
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
          <LanguageToggle />
        </div>
      </div>
    </header>
  );
}

function LanguageToggle() {
  const { lang, setLang, t } = useLanguage();

  return (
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
  );
}
