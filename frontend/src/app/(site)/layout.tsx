import type { ReactNode } from "react";
import { SiteHeader } from "@/components/Header";
import { PageMain } from "@/components/PageMain";

/** Every page except the ones patients open from a link or a QR code. */
export default function SiteLayout({ children }: { children: ReactNode }) {
  return (
    <>
      <SiteHeader />
      <PageMain>{children}</PageMain>
    </>
  );
}
