"use client";

import Link from "next/link";
import { useLanguage } from "@/i18n/LanguageProvider";
import { CONTACT_EMAIL } from "@/lib/contact";
import { ThemeToggle } from "./ThemeToggle";

const footerLink =
  "inline-flex min-h-11 items-center rounded-lg text-sm font-semibold text-stone-700 underline-offset-4 hover:text-teal-800 hover:underline";

/** Hidden in print, so that it never shows on the QR counter poster. */
export function Footer() {
  const { t } = useLanguage();
  const f = t.footer;

  return (
    <footer
      aria-label={f.label}
      className="border-t border-stone-200/90 bg-surface print:hidden"
    >
      <div className="mx-auto max-w-6xl px-4 py-8 sm:px-6">
        <div className="flex flex-col gap-5 md:flex-row md:items-start md:justify-between md:gap-12">
          <div>
            <p className="text-lg font-bold tracking-tight text-stone-900">
              Créneau<span className="text-teal-700">Libre</span>
            </p>
            <p className="mt-1 max-w-[44ch] text-sm text-stone-600">
              {f.tagline}
            </p>
          </div>
          <nav aria-label={f.links}>
            <ul className="flex flex-col sm:flex-row sm:flex-wrap sm:gap-x-6 md:justify-end">
              <li>
                <Link href="/privacy" className={footerLink}>
                  {f.privacy}
                </Link>
              </li>
              <li>
                <Link href="/terms" className={footerLink}>
                  {f.terms}
                </Link>
              </li>
              <li>
                <a href={`mailto:${CONTACT_EMAIL}`} className={footerLink}>
                  {CONTACT_EMAIL}
                </a>
              </li>
            </ul>
          </nav>
        </div>
        <div className="mt-6 flex flex-wrap items-center justify-between gap-4 border-t border-stone-200 pt-5">
          <p className="text-sm text-stone-600">{f.copyright}</p>
          <ThemeToggle />
        </div>
      </div>
    </footer>
  );
}
