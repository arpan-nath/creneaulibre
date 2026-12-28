"use client";

import {
  createContext,
  useContext,
  useEffect,
  useState,
  type ReactNode,
} from "react";

type SetClinicName = (name: string | null) => void;

/** Split in two, so that a page setting the name does not render again. */
const ClinicNameContext = createContext<string | null>(null);
const SetClinicNameContext = createContext<SetClinicName>(() => {});

/** Lets a patient page show the name of its clinic in the shared header. */
export function PatientClinicProvider({ children }: { children: ReactNode }) {
  const [clinicName, setClinicName] = useState<string | null>(null);
  return (
    <SetClinicNameContext value={setClinicName}>
      <ClinicNameContext value={clinicName}>{children}</ClinicNameContext>
    </SetClinicNameContext>
  );
}

/** Name of the clinic behind the current patient page, null until known. */
export function usePatientClinicName(): string | null {
  return useContext(ClinicNameContext);
}

/** To call from a patient page. The name is cleared when the page goes away. */
export function usePublishClinicName(name: string | null | undefined): void {
  const setClinicName = useContext(SetClinicNameContext);
  useEffect(() => {
    setClinicName(name?.trim() || null);
    return () => setClinicName(null);
  }, [name, setClinicName]);
}
