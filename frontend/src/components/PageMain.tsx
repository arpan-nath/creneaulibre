import type { ReactNode } from "react";

export const MAIN_ID = "main";

/**
 * Main element of every layout: target of the skip link, and of the focus after
 * a navigation. At least as tall as the screen, so that the footer stays below
 * the fold instead of jumping when the content loads. 4rem: under the height of
 * the header.
 */
export function PageMain({ children }: { children: ReactNode }) {
  return (
    <main
      id={MAIN_ID}
      tabIndex={-1}
      className="min-h-[calc(100lvh-4rem)] flex-1 outline-none print:min-h-0"
    >
      {children}
    </main>
  );
}
