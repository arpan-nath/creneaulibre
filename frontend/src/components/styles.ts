const button =
  "inline-flex items-center justify-center gap-2 rounded-xl text-center font-semibold transition-[color,background-color,border-color,box-shadow,transform] duration-150 not-disabled:active:translate-y-px disabled:cursor-not-allowed motion-reduce:transition-none";

export const primaryButton = `${button} min-h-12 bg-brand px-5 py-3 text-white shadow-button not-disabled:hover:bg-brand-strong disabled:bg-stone-200 disabled:text-stone-600 disabled:shadow-none`;

export const secondaryButton = `${button} min-h-11 border border-stone-300 bg-surface px-4 py-2 text-sm text-stone-800 shadow-button not-disabled:hover:border-stone-400 not-disabled:hover:bg-stone-50 disabled:text-stone-500 disabled:shadow-none`;

export const dangerButton = `${button} min-h-11 bg-danger px-4 py-2 text-sm text-white shadow-button not-disabled:hover:bg-danger-strong disabled:bg-stone-200 disabled:text-stone-600 disabled:shadow-none`;

/** White surface raised above the warm canvas. */
export const surface =
  "rounded-2xl border border-stone-200/90 bg-surface shadow-card";

export const card = `${surface} p-5 sm:p-7`;

/** Width and gutters shared by the dashboard pages. */
export const pageShell = "mx-auto w-full max-w-6xl px-4 py-5 sm:px-6 lg:px-8 lg:py-8";

/** Single centred card: sign-in and the public pages opened from a link. */
export const narrowShell = "mx-auto w-full max-w-lg px-4 py-6 sm:py-14";

export const sectionTitle = "text-xl font-semibold tracking-tight";

export const textLink =
  "font-semibold text-teal-800 underline decoration-teal-800/40 underline-offset-4 hover:decoration-teal-800";

/** Needs attention, but nothing is broken. */
export const noticeBox =
  "rounded-xl border border-amber-300/80 bg-amber-50 p-3 text-sm text-amber-950";

export const infoBox = "rounded-xl bg-stone-100 p-3 text-sm text-stone-700";

/** Track and items of a segmented control. */
export const segmentTrack = "rounded-xl bg-stone-200/70 p-1";
export const segmentItem =
  "min-h-11 rounded-lg font-semibold text-stone-700 transition-colors hover:text-stone-950";

export const skeleton = "rounded-lg bg-stone-200 motion-safe:animate-pulse";
