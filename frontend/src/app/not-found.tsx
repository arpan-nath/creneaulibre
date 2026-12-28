import type { Metadata } from "next";
import { NotFoundContent } from "@/components/NotFoundContent";
import SiteLayout from "./(site)/layout";

export const metadata: Metadata = { title: "Page introuvable" };

/** Unmatched URLs belong to no route group, so the site layout is added here. */
export default function NotFound() {
  return (
    <SiteLayout>
      <NotFoundContent />
    </SiteLayout>
  );
}
