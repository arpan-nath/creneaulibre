"use client";

import Link from "next/link";
import { useLanguage } from "@/i18n/LanguageProvider";
import type { ServiceDto, SlotDto, WaitlistEntryDto } from "@/types/api";
import { card, sectionTitle, textLink } from "../styles";
import { QR, SERVICES } from "./navigation";

/**
 * First steps of a new clinic, checked off from its own data. Gone once it has
 * both people waiting and appointments, which is all CréneauLibre needs to work.
 */
export function GettingStarted({
  services,
  slots,
  waitlist,
}: {
  services: ServiceDto[];
  slots: SlotDto[];
  waitlist: WaitlistEntryDto[];
}) {
  const { t } = useLanguage();
  const d = t.dashboard;
  if (slots.length > 0 && waitlist.length > 0) return null;

  const steps = [
    {
      title: d.startServices,
      text: d.startServicesText,
      link: d.startServicesLink,
      href: SERVICES.href,
      done: services.some(({ priceCents }) => priceCents != null),
    },
    {
      title: d.startQr,
      text: d.startQrText,
      link: d.startQrLink,
      href: QR.href,
      done: waitlist.length > 0,
    },
    {
      title: d.startSlots,
      text: d.startSlotsText,
      link: d.startSlotsLink,
      href: "/dashboard/calendar",
      done: slots.length > 0,
    },
  ];

  return (
    <section
      aria-labelledby="start-title"
      className={`${card} mb-6 lg:order-first`}
    >
      <h2 id="start-title" className={sectionTitle}>
        {d.startTitle}
      </h2>
      <p className="mt-1 text-stone-700">{d.startIntro}</p>
      <ol className="mt-5 grid gap-5 md:grid-cols-3 md:gap-6">
        {steps.map(({ title, text, link, href, done }, index) => (
          <li key={href} className="flex gap-3">
            <span
              aria-hidden="true"
              className={`flex size-8 shrink-0 items-center justify-center rounded-full text-sm font-semibold tabular-nums ${
                done ? "bg-brand text-white" : "bg-teal-50 text-teal-900"
              }`}
            >
              {done ? (
                <svg
                  viewBox="0 0 24 24"
                  className="size-4.5"
                  fill="none"
                  stroke="currentColor"
                  strokeWidth="3"
                  strokeLinecap="round"
                  strokeLinejoin="round"
                >
                  <path d="m5 12.5 4.5 4.5L19 7.5" />
                </svg>
              ) : (
                index + 1
              )}
            </span>
            <div className="min-w-0">
              <h3 className="pt-1 font-semibold">
                {title}
                <span className="sr-only">
                  , {done ? d.startDone : d.startTodo}
                </span>
              </h3>
              {!done && (
                <>
                  <p className="mt-1 text-sm text-stone-700">{text}</p>
                  <Link
                    href={href}
                    className={`${textLink} inline-flex min-h-11 items-center text-sm`}
                  >
                    {link}
                  </Link>
                </>
              )}
            </div>
          </li>
        ))}
      </ol>
    </section>
  );
}
