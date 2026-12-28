import { useMemo, useSyncExternalStore, type ComponentProps } from "react";
import { act } from "@testing-library/react";

/**
 * In-memory router, to use in place of the one of Next:
 * vi.mock("next/navigation", () => import("@/test/navigation"));
 * vi.mock("next/link", () => import("@/test/navigation"));
 */
let entries = ["/"];
let index = 0;
const listeners = new Set<() => void>();

function set(nextEntries: string[], nextIndex: number) {
  entries = nextEntries;
  index = nextIndex;
  listeners.forEach((listener) => listener());
}

export const currentUrl = () => entries[index];

/** Starts a new history at this URL. */
export function visit(url: string) {
  act(() => set([url], 0));
}

export function goBack() {
  act(() => set(entries, index - 1));
}

const router = {
  push: (url: string) => set([...entries.slice(0, index + 1), url], index + 1),
  replace: (url: string) => set([...entries.slice(0, index), url], index),
};

function useUrl() {
  const url = useSyncExternalStore((listener) => {
    listeners.add(listener);
    return () => listeners.delete(listener);
  }, currentUrl);
  return new URL(url, "http://localhost");
}

export const useRouter = () => router;
export const usePathname = () => useUrl().pathname;
export function useSearchParams() {
  const { search } = useUrl();
  return useMemo(() => new URLSearchParams(search), [search]);
}

export default function Link({
  href,
  onClick,
  ...props
}: ComponentProps<"a"> & { href: string }) {
  return (
    <a
      {...props}
      href={href}
      onClick={(event) => {
        event.preventDefault();
        onClick?.(event);
        router.push(href);
      }}
    />
  );
}
