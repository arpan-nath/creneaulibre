"use client";

import { useEffect, type ReactNode } from "react";
import { startSession } from "@/lib/session";

/** Reads the session once per page load, for the header and every page. */
export function SessionProvider({ children }: { children: ReactNode }) {
  useEffect(() => startSession(), []);
  return children;
}
