import type { ReactNode } from "react";
import { PatientHeader } from "@/components/Header";
import { PageMain } from "@/components/PageMain";
import { PatientClinicProvider } from "@/components/PatientClinicProvider";

/** Pages that patients open from a link or a QR code: no clinic links. */
export default function PatientLayout({ children }: { children: ReactNode }) {
  return (
    <PatientClinicProvider>
      <PatientHeader />
      <PageMain>{children}</PageMain>
    </PatientClinicProvider>
  );
}
