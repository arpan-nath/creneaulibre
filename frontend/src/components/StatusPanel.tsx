"use client";

import { useEffect, useRef, type ReactNode } from "react";

export type StatusTone = "success" | "taken" | "expired" | "notFound" | "error";

const TONES: Record<StatusTone, { badge: string; path: string }> = {
  success: { badge: "bg-emerald-100 text-emerald-800", path: "m5 12.5 4.5 4.5L19 7.5" },
  taken: {
    badge: "bg-teal-100 text-teal-900",
    path: "M9 11a3.5 3.5 0 1 0 0-7 3.5 3.5 0 0 0 0 7Zm-6 9c0-3.5 2.5-6 6-6s6 2.5 6 6m1-9 5 5m0-5-5 5",
  },
  expired: {
    badge: "bg-amber-100 text-amber-800",
    path: "M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18Zm0-14v5l3.5 2",
  },
  notFound: {
    badge: "bg-stone-200 text-stone-700",
    path: "M10.5 17a6.5 6.5 0 1 0 0-13 6.5 6.5 0 0 0 0 13Zm5-1.5L20 20",
  },
  error: {
    badge: "bg-rose-100 text-rose-800",
    path: "M12 4 2.5 20h19L12 4Zm0 6v4.5m0 2.5v.1",
  },
};

interface StatusPanelProps {
  tone: StatusTone;
  title: string;
  text: string;
  children?: ReactNode;
}

/** Résultat d'une action. Le titre prend le focus pour être annoncé. */
export function StatusPanel({ tone, title, text, children }: StatusPanelProps) {
  const titleRef = useRef<HTMLHeadingElement>(null);
  const { badge, path } = TONES[tone];

  useEffect(() => {
    titleRef.current?.focus();
  }, []);

  return (
    <div>
      <span
        className={`mb-5 flex size-14 items-center justify-center rounded-full ${badge}`}
      >
        <svg
          aria-hidden="true"
          viewBox="0 0 24 24"
          className="size-7"
          fill="none"
          stroke="currentColor"
          strokeWidth="2"
          strokeLinecap="round"
          strokeLinejoin="round"
        >
          <path d={path} />
        </svg>
      </span>
      <h1
        ref={titleRef}
        tabIndex={-1}
        className="text-2xl font-bold tracking-tight text-balance outline-none"
      >
        {title}
      </h1>
      <p className="mt-2.5 break-words text-stone-700">{text}</p>
      {children}
    </div>
  );
}
