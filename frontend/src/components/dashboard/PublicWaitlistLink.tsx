"use client";

import { useState } from "react";
import { useLanguage } from "@/i18n/LanguageProvider";
import { FormAlert } from "../fields";
import { secondaryButton, sectionTitle } from "../styles";
import { ShareLink } from "./ShareLink";
import { fill } from "./shared";
import { downloadPng, downloadSvg, type WaitlistQr } from "./useWaitlistQr";

/** Sign-up page to give to the clients of the clinic, as a link or a QR code. */
export function PublicWaitlistLink({
  clinicName,
  clinicSlug,
  qr: { path, url, svg, failed },
}: {
  clinicName: string;
  clinicSlug: string;
  qr: WaitlistQr;
}) {
  const { t } = useLanguage();
  const d = t.dashboard;
  const [downloadFailed, setDownloadFailed] = useState(false);
  const fileName = `creneaulibre-${clinicSlug}`;

  async function save(action: () => void | Promise<void>) {
    setDownloadFailed(false);
    try {
      await action();
    } catch {
      setDownloadFailed(true);
    }
  }

  return (
    <section
      aria-labelledby="public-link-title"
      className="mt-8 grid grid-cols-[minmax(0,1fr)] gap-5 rounded-2xl bg-mist p-5 sm:grid-cols-[11rem_minmax(0,1fr)] sm:gap-7 sm:p-7"
    >
      <div className="mx-auto w-44 max-w-full sm:mx-0">
        {svg ? (
          <QrImage
            svg={svg}
            label={fill(d.qrAlt, { clinic: clinicName })}
            className="overflow-hidden rounded-xl border border-stone-200"
          />
        ) : (
          <p
            role="status"
            className="flex aspect-square items-center justify-center rounded-xl bg-stone-100 p-4 text-center text-sm text-stone-700"
          >
            {failed ? d.qrFailed : d.qrLoading}
          </p>
        )}
      </div>
      <div className="min-w-0">
        <h2 id="public-link-title" className={sectionTitle}>
          {d.publicLinkHeading}
        </h2>
        <p className="mt-1.5 max-w-prose text-stone-700">{d.publicLinkText}</p>
        <p className="mt-3 text-sm font-medium break-all text-teal-900">
          {url ?? path}
        </p>
        <ShareLink
          path={path}
          resolve={(base) => `${base}${path}`}
          target={d.publicLinkTitle}
          label={d.publicLinkTitle}
        />
        <div className="mt-4 grid grid-cols-2 gap-2 border-t border-teal-900/15 pt-4 sm:flex sm:flex-wrap">
          <button
            type="button"
            disabled={!svg}
            onClick={() => window.print()}
            className={`${secondaryButton} col-span-2`}
          >
            {d.printPoster}
          </button>
          <button
            type="button"
            disabled={!svg}
            onClick={() => svg && void save(() => downloadSvg(svg, fileName))}
            className={`${secondaryButton} px-2 sm:px-4`}
          >
            {d.downloadSvg}
          </button>
          <button
            type="button"
            disabled={!svg || !url}
            onClick={() => url && void save(() => downloadPng(url, fileName))}
            className={`${secondaryButton} px-2 sm:px-4`}
          >
            {d.downloadPng}
          </button>
        </div>
        <div className={downloadFailed ? "mt-3" : undefined}>
          <FormAlert message={downloadFailed && d.downloadFailed} />
        </div>
      </div>
    </section>
  );
}

/** Letter-size poster for the front desk, which only exists on paper. */
export function CounterPoster({
  clinicName,
  qr: { url, svg },
}: {
  clinicName: string;
  qr: WaitlistQr;
}) {
  const { t } = useLanguage();
  const d = t.dashboard;
  if (!url || !svg) return null;
  return (
    <div className="counter-poster hidden w-full flex-col items-center justify-between bg-white px-[0.9in] py-[0.8in] text-center text-stone-950 print:flex">
      <p className="line-clamp-2 text-4xl font-bold tracking-tight text-balance break-words text-teal-900">
        {clinicName}
      </p>
      <div>
        <p className="text-6xl leading-[1.05] font-bold tracking-tight text-balance">
          {d.posterTitle}
        </p>
        <p className="mx-auto mt-6 max-w-[30ch] text-2xl leading-snug text-balance">
          {d.posterText}
        </p>
      </div>
      <QrImage
        svg={svg}
        label={fill(d.qrAlt, { clinic: clinicName })}
        className="w-[4.2in] overflow-hidden rounded-2xl border-4 border-teal-900"
      />
      <div>
        <p className="text-lg text-stone-700">{d.posterUrl}</p>
        <p className="mt-1 text-xl font-semibold break-all">
          {url.replace(/^https?:\/\//, "")}
        </p>
        <p className="mt-8 text-base font-bold tracking-tight text-stone-700">
          CréneauLibre
        </p>
      </div>
    </div>
  );
}

function QrImage({
  svg,
  label,
  className,
}: {
  svg: string;
  label: string;
  className: string;
}) {
  return (
    <div
      role="img"
      aria-label={label}
      className={`${className} [&>svg]:block [&>svg]:h-auto [&>svg]:w-full`}
      // Safe: markup generated here by the qrcode library, made of paths only.
      dangerouslySetInnerHTML={{ __html: svg }}
    />
  );
}
