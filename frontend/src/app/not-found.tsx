import type { Metadata } from "next";
import SiteLayout from "./(site)/layout";

export const metadata: Metadata = {
  title: { absolute: "404: This page could not be found." },
};

/** Unmatched URLs belong to no route group, so the site layout is added here. */
export default function NotFound() {
  return (
    <SiteLayout>
      <div className="mx-auto max-w-6xl px-4 py-24 text-center sm:px-6">
        <h1 className="text-2xl font-bold tracking-tight">404</h1>
        <p className="mt-2.5 text-stone-700">This page could not be found.</p>
      </div>
    </SiteLayout>
  );
}
