"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { Suspense } from "react";
import { LANGS } from "@/i18n/dictionaries";
import { useLanguage } from "@/i18n/LanguageProvider";
import { useSession } from "@/lib/session";
import { usePatientClinicName } from "./PatientClinicProvider";
import { primaryButton } from "./styles";

/** No link on purpose: nothing should lead a patient away from the page. */
export function PatientHeader() {
  const clinicName = usePatientClinicName();

  return (
    <header className="border-b border-stone-200 bg-surface print:hidden">
      <div className="mx-auto flex min-h-16 max-w-6xl flex-wrap items-center justify-between gap-x-3 gap-y-1 py-2 pr-3 pl-5 sm:px-6">
        {clinicName ? (
          <p className="min-w-0 flex-[1_1_9rem] text-[0.9375rem] leading-tight font-semibold break-words text-stone-900">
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
  const pathname = usePathname();
  return (
    <SiteHeaderBar
      wide={pathname?.startsWith("/dashboard")}
      onLogin={pathname === "/login"}
    />
  );
}

/** `wide` lines the brand up with the sidebar of the dashboard. */
function SiteHeaderBar({
  wide = false,
  onLogin = false,
}: {
  wide?: boolean;
  onLogin?: boolean;
}) {
  const { t } = useLanguage();
  const signedIn = useSession().status === "authenticated";

  return (
    <header className="border-b border-stone-200/90 bg-surface print:hidden">
      <div
        className={`mx-auto flex max-w-6xl flex-wrap items-center justify-between gap-x-2 px-4 py-2.5 sm:gap-x-3 sm:px-6 ${wide ? "lg:max-w-none" : ""}`}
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
            <rect width="32" height="32" rx="8" className="fill-brand" />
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
        {/* The basis lets the link wrap its text on small phones, while a much
            larger text size moves the whole group to a second row. */}
        <div className="flex min-w-0 flex-[1_1_9rem] items-center justify-end gap-2 sm:gap-4">
          <Link
            href={signedIn ? "/dashboard" : "/login"}
            className="inline-flex min-h-11 min-w-0 items-center rounded-lg px-1 text-center text-sm font-semibold text-stone-700 hover:text-teal-800 max-[22.5rem]:text-xs"
          >
            {signedIn ? t.header.dashboard : t.header.login}
          </Link>
          {/* On a phone, the page itself starts with this button. */}
          {!signedIn && !onLogin && (
            <Link
              href="/login?mode=register"
              className={`${primaryButton} min-h-11 px-4 py-2 text-sm max-sm:hidden`}
            >
              {t.header.trial}
            </Link>
          )}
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
          className="min-h-11 min-w-11 rounded-[0.625rem] text-sm font-semibold text-stone-600 transition-colors hover:text-stone-900 aria-pressed:bg-surface aria-pressed:text-teal-800 aria-pressed:shadow-button"
        >
          {code.toUpperCase()}
        </button>
      ))}
    </div>
  );
}
