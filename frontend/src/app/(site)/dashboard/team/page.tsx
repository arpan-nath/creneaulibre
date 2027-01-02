import type { Metadata } from "next";
import { Team } from "@/components/team/Team";

export const metadata: Metadata = {
  title: "Équipe",
  description: "Gérez les membres et les invitations de votre établissement.",
  robots: { index: false, follow: false },
};

export default function TeamPage() {
  return <Team />;
}
