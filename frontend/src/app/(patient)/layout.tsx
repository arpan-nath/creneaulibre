import type { ReactNode } from "react";
import { PatientHeader } from "@/components/Header";
import { PatientClinicProvider } from "@/components/PatientClinicProvider";

/** Pages that patients open from a link or a QR code: no clinic links. */
export default function PatientLayout({ children }: { children: ReactNode }) {
  return (
    <PatientClinicProvider>
      <PatientHeader />
      <main className="flex-1">{children}</main>
    </PatientClinicProvider>
  );
}
