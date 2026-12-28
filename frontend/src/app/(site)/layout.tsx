import type { ReactNode } from "react";
import { SiteHeader } from "@/components/Header";

/** Every page except the ones patients open from a link or a QR code. */
export default function SiteLayout({ children }: { children: ReactNode }) {
  return (
    <>
      <SiteHeader />
      <main className="flex-1">{children}</main>
    </>
  );
}
