"use client";

import QRCode from "qrcode";
import { useEffect, useState } from "react";
import { useOrigin } from "./ShareLink";

/**
 * Quiet zone and colours shared by the screen, the poster and the files. The QR
 * code standard asks for a quiet zone of 4 modules.
 */
const QR_OPTIONS = {
  margin: 4,
  color: { dark: "#1c1917", light: "#ffffff" },
};
const PNG_WIDTH = 1024;

export interface WaitlistQr {
  path: string;
  /** null while prerendering and hydrating. */
  url: string | null;
  /** SVG markup, null until it is ready. */
  svg: string | null;
  failed: boolean;
}

/** Public sign-up page of a clinic and its QR code, generated locally. */
export function useWaitlistQr(clinicSlug: string): WaitlistQr {
  const origin = useOrigin();
  const path = `/waitlist/${encodeURIComponent(clinicSlug)}`;
  const url = origin && `${origin}${path}`;
  const [result, setResult] = useState<{
    url: string;
    svg: string | null;
  } | null>(null);

  useEffect(() => {
    if (!url) return;
    let stale = false;
    QRCode.toString(url, { ...QR_OPTIONS, type: "svg" }).then(
      (svg) => {
        if (!stale) setResult({ url, svg });
      },
      () => {
        if (!stale) setResult({ url, svg: null });
      },
    );
    return () => {
      stale = true;
    };
  }, [url]);

  const current = result?.url === url ? result : null;
  return {
    path,
    url,
    svg: current?.svg ?? null,
    failed: current !== null && current.svg === null,
  };
}

function download(href: string, fileName: string) {
  const link = document.createElement("a");
  link.href = href;
  link.download = fileName;
  document.body.append(link);
  link.click();
  link.remove();
}

export function downloadSvg(svg: string, name: string) {
  const href = URL.createObjectURL(new Blob([svg], { type: "image/svg+xml" }));
  download(href, `${name}.svg`);
  // Some browsers read the blob after the click has returned.
  setTimeout(() => URL.revokeObjectURL(href), 10_000);
}

export async function downloadPng(url: string, name: string) {
  const options = { ...QR_OPTIONS, width: PNG_WIDTH };
  download(await QRCode.toDataURL(url, options), `${name}.png`);
}
