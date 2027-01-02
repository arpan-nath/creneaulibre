import type { Metadata } from "next";
import { CalendarSync } from "@/components/calendar/CalendarSync";

export const metadata: Metadata = {
  title: "Calendrier",
  description:
    "Abonnez-vous au calendrier de votre établissement ou importez un fichier .ics.",
  robots: { index: false, follow: false },
};

export default function CalendarPage() {
  return <CalendarSync />;
}
