"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import type { ReactNode } from "react";
import { useLanguage } from "@/i18n/LanguageProvider";
import { CONTACT_EMAIL } from "@/lib/contact";
import { formatCadCents } from "@/lib/currency";
import { useSession } from "@/lib/session";
import { fill } from "./dashboard/shared";
import { FormAlert } from "./fields";
import {
  card,
  primaryButton,
  secondaryButton,
  surface,
  textLink,
} from "./styles";
import { useDemoLogin } from "./useDemoLogin";

const REGISTER = "/login?mode=register";
const container = "mx-auto w-full max-w-6xl px-4 sm:px-6";
const heading = "text-3xl font-bold tracking-tight text-balance sm:text-4xl";

export function HomeContent() {
  const { t } = useLanguage();
  const h = t.home;
  const steps = [
    { title: h.step1Title, text: h.step1Text },
    { title: h.step2Title, text: h.step2Text },
    { title: h.step3Title, text: h.step3Text },
  ];

  return (
    <>
      <section
        className={`${container} grid items-center gap-12 pt-10 pb-16 sm:pt-16 sm:pb-24 lg:grid-cols-[minmax(0,1.1fr)_minmax(0,1fr)] lg:gap-16`}
      >
        <div>
          <h1 className="text-4xl font-bold tracking-tight text-balance sm:text-5xl lg:text-[3.5rem] lg:leading-[1.05]">
            {h.title}
          </h1>
          <p className="mt-5 max-w-[56ch] text-lg text-stone-700">{h.intro}</p>
          <HeroActions />
          <ul className="mt-8 space-y-2 border-t border-stone-200 pt-6">
            {[h.assurance1, h.assurance2, h.assurance3].map((text) => (
              <Benefit key={text}>{text}</Benefit>
            ))}
          </ul>
          <p className="mt-5 max-w-[56ch] text-sm text-stone-600">
            {h.audience}
          </p>
        </div>
        <SchedulePreview />
      </section>

      <section
        id="how"
        aria-labelledby="how-title"
        className="border-y border-stone-200/90 bg-surface"
      >
        <div className={`${container} py-14 sm:py-20`}>
          <h2 id="how-title" className={heading}>
            {h.howTitle}
          </h2>
          <ol className="mt-10 grid gap-8 md:grid-cols-3 md:gap-10">
            {steps.map((step, index) => (
              <li key={index} className="flex gap-4 md:block">
                <span
                  aria-hidden="true"
                  className="flex size-10 shrink-0 items-center justify-center rounded-full bg-brand font-semibold text-white tabular-nums"
                >
                  {index + 1}
                </span>
                <div className="md:mt-5">
                  <h3 className="text-lg font-semibold tracking-tight">
                    {step.title}
                  </h3>
                  <p className="mt-1.5 max-w-[42ch] text-stone-700">
                    {step.text}
                  </p>
                </div>
              </li>
            ))}
          </ol>
          <div className="mt-12 grid gap-8 border-t border-stone-200 pt-10 md:grid-cols-2 md:gap-12">
            <div>
              <h3 className="text-lg font-semibold tracking-tight">
                {h.clinicsTitle}
              </h3>
              <p className="mt-1.5 max-w-[56ch] text-stone-700">
                {h.clinicsText}
              </p>
            </div>
            <div>
              <h3 className="text-lg font-semibold tracking-tight">
                {h.patientsTitle}
              </h3>
              <p className="mt-1.5 max-w-[56ch] text-stone-700">
                {h.patientsText}
              </p>
            </div>
          </div>
        </div>
      </section>

      <Start />
      <Pricing />
      <Faq />
      <Closing />
    </>
  );
}

function HeroActions() {
  const { t } = useLanguage();
  const h = t.home;
  const router = useRouter();
  const signedIn = useSession().status === "authenticated";
  const demo = useDemoLogin(() => router.push("/dashboard"));

  // Starting a demo would replace the session of someone already signed in.
  if (signedIn && !demo.pending) {
    return (
      <Link
        href="/dashboard"
        className={`${primaryButton} mt-8 w-full sm:w-auto`}
      >
        {h.openDashboard}
      </Link>
    );
  }

  return (
    <div className="mt-8">
      <div className="flex flex-col gap-3 sm:flex-row">
        <button
          type="button"
          disabled={demo.pending}
          onClick={() => void demo.start()}
          className={`${primaryButton} sm:px-6`}
        >
          {demo.pending ? t.demo.starting : t.demo.cta}
        </button>
        <Link
          href={REGISTER}
          className={`${secondaryButton} min-h-12 px-5 text-base! sm:px-6`}
        >
          {h.register}
        </Link>
      </div>
      <p className="mt-3 text-sm text-stone-600">{h.demoHint}</p>
      <p role="status" className="sr-only">
        {demo.pending && t.demo.starting}
      </p>
      <div className={demo.error ? "mt-4" : undefined}>
        <FormAlert message={demo.error && t.demo[demo.error]} />
      </div>
    </div>
  );
}

/** What a clinic needs, and what it does first. */
function Start() {
  const { t } = useLanguage();
  const h = t.home;
  const steps = [
    { title: h.start1Title, text: h.start1Text },
    { title: h.start2Title, text: h.start2Text },
    { title: h.start3Title, text: h.start3Text },
  ];
  return (
    <section
      id="start"
      aria-labelledby="start-title"
      className={`${container} pt-14 sm:pt-20`}
    >
      <div className="max-w-2xl">
        <h2 id="start-title" className={heading}>
          {h.startTitle}
        </h2>
        <p className="mt-3 text-lg text-stone-700">{h.startIntro}</p>
      </div>
      <ul className="mt-8 grid gap-5 md:grid-cols-3">
        {steps.map(({ title, text }) => (
          <li key={title} className="rounded-2xl bg-mist p-5 sm:p-6">
            <h3 className="text-lg font-semibold tracking-tight">{title}</h3>
            <p className="mt-1.5 text-stone-700">{text}</p>
          </li>
        ))}
      </ul>
    </section>
  );
}

function Faq() {
  const { t } = useLanguage();
  const h = t.home;
  return (
    <section
      id="faq"
      aria-labelledby="faq-title"
      className="border-t border-stone-200/90 bg-surface"
    >
      <div
        className={`${container} grid gap-8 py-14 sm:py-20 lg:grid-cols-[minmax(0,1fr)_minmax(0,2fr)] lg:gap-16`}
      >
        <div>
          <h2 id="faq-title" className={heading}>
            {h.faqTitle}
          </h2>
          <Link
            href="/privacy"
            className={`${textLink} mt-3 inline-flex min-h-11 items-center`}
          >
            {h.faqPrivacy}
          </Link>
        </div>
        <div className="divide-y divide-stone-200 border-y border-stone-200">
          {h.faq.map(({ question, answer }) => (
            <details key={question} className="group">
              <summary className="flex min-h-14 cursor-pointer list-none items-center justify-between gap-4 rounded-lg py-4 font-semibold hover:text-teal-800 [&::-webkit-details-marker]:hidden">
                {question}
                <svg
                  aria-hidden="true"
                  viewBox="0 0 24 24"
                  className="size-5 shrink-0 text-teal-700 transition-transform group-open:rotate-180 motion-reduce:transition-none"
                  fill="none"
                  stroke="currentColor"
                  strokeWidth="2.5"
                  strokeLinecap="round"
                  strokeLinejoin="round"
                >
                  <path d="m6 9 6 6 6-6" />
                </svg>
              </summary>
              <p className="max-w-[65ch] pb-5 text-stone-700">{answer}</p>
            </details>
          ))}
        </div>
      </div>
    </section>
  );
}

function Closing() {
  const { t } = useLanguage();
  const h = t.home;
  const signedIn = useSession().status === "authenticated";
  return (
    <section
      aria-labelledby="closing-title"
      className={`${container} py-14 text-center sm:py-20`}
    >
      <h2 id="closing-title" className={heading}>
        {h.closingTitle}
      </h2>
      <p className="mt-3 text-lg text-stone-700">{h.closingText}</p>
      <Link
        href={signedIn ? "/dashboard" : REGISTER}
        className={`${primaryButton} mt-7 w-full sm:w-auto sm:px-8`}
      >
        {signedIn ? h.openDashboard : h.planCta}
      </Link>
      <p className="mt-5 text-stone-700">
        {h.closingContact}{" "}
        <a
          href={`mailto:${CONTACT_EMAIL}`}
          className={`${textLink} inline-flex min-h-11 max-w-full items-center break-all`}
        >
          {CONTACT_EMAIL}
        </a>
      </p>
    </section>
  );
}

/** Fictional day, where a cancellation was filled from the waitlist. */
function SchedulePreview() {
  const { t, lang } = useLanguage();
  const h = t.home;
  const time = (hour: number, minutes: string) =>
    lang === "fr" ? `${hour}\u00a0h\u00a0${minutes}` : `${hour}:${minutes}`;

  return (
    <figure className={`${surface} min-w-0 overflow-hidden shadow-lifted`}>
      <figcaption className="flex items-baseline justify-between gap-3 border-b border-stone-200 px-5 py-4">
        <span className="text-lg font-semibold tracking-tight">
          {h.previewDay}
        </span>
        <span className="text-sm text-stone-600">{h.previewTitle}</span>
      </figcaption>
      <ul className="divide-y divide-stone-200/80 px-2 py-2">
        <PreviewSlot
          time={time(9, "00")}
          service={h.previewServiceA}
          person="Marc-André B."
          status={h.previewBooked}
        />
        <li className="rounded-xl border border-teal-700/30 bg-teal-50 px-3 py-4">
          <div className="flex gap-3 sm:gap-4">
            <span className="w-16 shrink-0 font-semibold tabular-nums">
              {time(10, "30")}
            </span>
            <div className="min-w-0 flex-1">
              <div className="flex flex-wrap items-start justify-between gap-x-2 gap-y-1">
                <p className="min-w-0 font-semibold">{h.previewServiceB}</p>
                <span className="shrink-0 rounded-full bg-brand px-2.5 py-0.5 text-xs font-semibold text-white">
                  {h.previewFilled}
                </span>
              </div>
              <p className="mt-1.5 text-sm text-stone-600">
                <span className="line-through">Nathalie G.</span>
                {" · "}
                {fill(h.previewCancelled, { time: time(8, "12") })}
              </p>
              <p className="mt-0.5 text-sm font-semibold text-teal-900">
                {fill(h.previewFilledBy, {
                  name: "Samuel T.",
                  time: time(8, "19"),
                })}
              </p>
            </div>
          </div>
        </li>
        <PreviewSlot
          time={time(11, "30")}
          service={h.previewServiceC}
          person="Fatima E."
          status={h.previewBooked}
        />
        <PreviewSlot
          time={time(13, "15")}
          service={h.previewServiceD}
          person="Léa P."
          status={h.previewBooked}
        />
      </ul>
      <p className="flex items-baseline justify-between gap-3 border-t border-stone-200 bg-canvas px-5 py-4">
        <span className="text-stone-700">{h.previewSaved}</span>
        <strong className="text-xl font-bold tracking-tight text-teal-900 tabular-nums">
          {formatCadCents(12_500, lang)}
        </strong>
      </p>
    </figure>
  );
}

function PreviewSlot(props: {
  time: string;
  service: string;
  person: string;
  status: string;
}) {
  return (
    <li className="flex gap-3 border-0 px-3 py-3.5 sm:gap-4">
      <span className="w-16 shrink-0 font-medium text-stone-700 tabular-nums">
        {props.time}
      </span>
      <div className="min-w-0 flex-1">
        <p className="font-medium">{props.service}</p>
        <p className="text-sm text-stone-600">{props.person}</p>
      </div>
      <span className="shrink-0 text-sm text-stone-600">{props.status}</span>
    </li>
  );
}

function Pricing() {
  const { t } = useLanguage();
  const h = t.home;
  const b = t.billing;
  return (
    <section
      id="pricing"
      aria-labelledby="pricing-title"
      className={`${container} py-14 sm:py-20`}
    >
      <div className="max-w-2xl">
        <h2 id="pricing-title" className={heading}>
          {h.pricingTitle}
        </h2>
        <p className="mt-3 text-lg text-stone-700">{h.pricingIntro}</p>
      </div>
      <ul className="mt-8 grid grid-cols-[minmax(0,1fr)] gap-5 md:grid-cols-2">
        <Plan
          name={b.planSolo}
          price={b.priceSolo}
          audience={h.planSoloFor}
          benefits={[h.planSolo1, h.planSolo2, h.planSolo3]}
        />
        <Plan
          name={b.planClinic}
          price={b.priceClinic}
          audience={h.planClinicFor}
          benefits={[h.planClinic1, h.planClinic2, h.planClinic3]}
        />
      </ul>
    </section>
  );
}

function Plan({
  name,
  price,
  audience,
  benefits,
}: {
  name: string;
  price: string;
  audience: string;
  benefits: readonly string[];
}) {
  const { t } = useLanguage();
  const h = t.home;
  return (
    <li className={`${card} flex flex-col`}>
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="text-xl font-semibold tracking-tight">{name}</h3>
        <span className="rounded-full bg-teal-50 px-3 py-1 text-sm font-semibold text-teal-900 ring-1 ring-teal-800/20 ring-inset">
          {h.trialBadge}
        </span>
      </div>
      <p className="mt-1 text-stone-700">{audience}</p>
      <p className="mt-5 text-3xl font-bold tracking-tight tabular-nums">
        {price}
      </p>
      <ul className="mt-6 mb-8 space-y-3">
        {benefits.map((benefit) => (
          <Benefit key={benefit}>{benefit}</Benefit>
        ))}
      </ul>
      <Link
        href={REGISTER}
        aria-label={`${h.planCta}, ${name}`}
        className={`${primaryButton} mt-auto w-full`}
      >
        {h.planCta}
      </Link>
    </li>
  );
}

function Benefit({ children }: { children: ReactNode }) {
  return (
    <li className="flex gap-3">
      <svg
        aria-hidden="true"
        viewBox="0 0 24 24"
        className="mt-0.5 size-5 shrink-0 text-teal-700"
        fill="none"
        stroke="currentColor"
        strokeWidth="2.5"
        strokeLinecap="round"
        strokeLinejoin="round"
      >
        <path d="m5 12.5 4.5 4.5L19 7.5" />
      </svg>
      <span className="min-w-0">{children}</span>
    </li>
  );
}
