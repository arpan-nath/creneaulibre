"use client";

import Link from "next/link";
import { useLanguage } from "@/i18n/LanguageProvider";
import { primaryButton } from "./styles";

export function HomeContent() {
  const { t, lang } = useLanguage();
  const h = t.home;
  const time = (hour: number, minutes: string) =>
    lang === "fr" ? `${hour} h ${minutes}` : `${hour}:${minutes}`;

  const steps = [
    { title: h.step1Title, text: h.step1Text },
    { title: h.step2Title, text: h.step2Text },
    { title: h.step3Title, text: h.step3Text },
  ];

  return (
    <>
      <section className="mx-auto grid max-w-5xl items-center gap-10 px-4 py-12 sm:py-20 md:grid-cols-[1.2fr_1fr]">
        <div>
          <h1 className="text-4xl font-bold tracking-tight text-balance sm:text-5xl">
            {h.title}
          </h1>
          <p className="mt-5 max-w-prose text-lg text-stone-700">{h.intro}</p>
          <div className="mt-8 flex flex-col gap-3 sm:flex-row sm:items-center sm:gap-6">
            <Link href="/login" className={primaryButton}>
              {h.cta}
            </Link>
            <a
              href="#how"
              className="py-2 text-center font-semibold text-teal-800 underline underline-offset-4"
            >
              {h.howLink}
            </a>
          </div>
        </div>

        <figure className="rounded-2xl border border-stone-200 bg-white p-5 shadow-sm">
          <figcaption className="text-sm font-medium text-stone-600">
            {h.demoTitle}
          </figcaption>
          <ul className="mt-3 space-y-2">
            <DemoSlot
              time={time(9, "00")}
              service={h.demoServiceB}
              status={h.demoBooked}
            />
            <li className="rounded-lg border-2 border-teal-700 bg-teal-50 p-3">
              <div className="flex gap-4">
                <span className="w-16 shrink-0 font-semibold tabular-nums">
                  {time(10, "30")}
                </span>
                <div>
                  <p className="font-medium">{h.demoServiceA}</p>
                  <p className="text-sm text-stone-600 line-through">
                    {h.demoCancelled}
                  </p>
                  <p className="text-sm font-semibold text-teal-800">
                    {h.demoFilled}
                  </p>
                </div>
              </div>
            </li>
            <DemoSlot
              time={time(11, "15")}
              service={h.demoServiceC}
              status={h.demoBooked}
            />
          </ul>
        </figure>
      </section>

      <section className="border-y border-stone-200 bg-white">
        <div className="mx-auto grid max-w-5xl gap-8 px-4 py-12 md:grid-cols-2 md:gap-12">
          <div>
            <h2 className="text-xl font-bold">{h.clinicsTitle}</h2>
            <p className="mt-2 text-stone-700">{h.clinicsText}</p>
          </div>
          <div>
            <h2 className="text-xl font-bold">{h.patientsTitle}</h2>
            <p className="mt-2 text-stone-700">{h.patientsText}</p>
          </div>
        </div>
      </section>

      <section
        id="how"
        aria-labelledby="how-title"
        className="mx-auto max-w-5xl px-4 py-12 sm:py-16"
      >
        <h2 id="how-title" className="text-3xl font-bold tracking-tight">
          {h.howTitle}
        </h2>
        <ol className="mt-8 grid gap-8 md:grid-cols-3">
          {steps.map((step, index) => (
            <li key={index} className="border-t-2 border-teal-700 pt-4">
              <span
                aria-hidden="true"
                className="text-2xl font-bold text-teal-700"
              >
                {index + 1}
              </span>
              <h3 className="mt-1 text-lg font-semibold">{step.title}</h3>
              <p className="mt-1 text-stone-700">{step.text}</p>
            </li>
          ))}
        </ol>
        <Link href="/login" className={`${primaryButton} mt-10 w-full sm:w-auto`}>
          {h.cta}
        </Link>
      </section>
    </>
  );
}

function DemoSlot(props: { time: string; service: string; status: string }) {
  return (
    <li className="flex gap-4 rounded-lg bg-stone-100 p-3">
      <span className="w-16 shrink-0 font-semibold tabular-nums">
        {props.time}
      </span>
      <div>
        <p className="font-medium">{props.service}</p>
        <p className="text-sm text-stone-600">{props.status}</p>
      </div>
    </li>
  );
}
