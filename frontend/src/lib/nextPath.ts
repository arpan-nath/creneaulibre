/** Only serves to resolve paths: no request is ever sent there. */
const BASE = "http://internal.invalid";

/**
 * The page to open after signing in, or null unless it is a path of this site.
 * The value comes from the URL, so anyone can write it in a link: it must never
 * lead to another site, nor back to /login.
 */
export function safeNextPath(value: string | null): string | null {
  // "//host" and "/\host" are other sites.
  if (!value || !/^\/(?!\/)/.test(value)) return null;
  // Browsers drop tabs and newlines, and read "\" as "/".
  if (/[\s\p{Cc}\\]/u.test(value)) return null;
  const { origin, pathname, search, hash } = new URL(value, BASE);
  // "/.//host" has the right origin, but its path is "//host" once resolved.
  if (origin !== BASE || pathname.startsWith("//")) return null;
  if (/^\/login(\/|$)/.test(pathname)) return null;
  return pathname + search + hash;
}

/** URL of the sign-in page. `next` is where to go afterwards, if not default. */
export function loginUrl(
  next?: string | null,
  mode: "login" | "register" = "login",
): string {
  const params = [];
  if (mode === "register") params.push("mode=register");
  // A slash needs no escaping in a query, and is easier to read as is.
  if (next) params.push(`next=${encodeURIComponent(next).replaceAll("%2F", "/")}`);
  return params.length > 0 ? `/login?${params.join("&")}` : "/login";
}
