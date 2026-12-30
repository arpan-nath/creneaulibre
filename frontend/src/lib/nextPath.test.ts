import { expect, it } from "vitest";
import { loginUrl, safeNextPath } from "./nextPath";

it.each([
  "/",
  "/admin/stats",
  "/dashboard?tab=waitlist#top",
  "/login-help",
  "/claim/a?back=https://example.com",
])("accepts the internal path %s", (path) => {
  expect(safeNextPath(path)).toBe(path);
});

it.each([
  null,
  "",
  "admin/stats",
  "https://evil.example",
  "https:/evil.example",
  "javascript:alert(1)",
  "//evil.example",
  "///evil.example",
  "/\\evil.example",
  "\\\\evil.example",
  "/admin\\stats",
  // Browsers drop these characters, which leaves "//evil.example".
  "/\t/evil.example",
  "/\n/evil.example",
  "/\r/evil.example",
  "\t//evil.example",
  " /admin/stats",
  "/admin/stats ",
  "/admin/\u0000stats",
  "/admin/\u007fstats",
  "/admin/\u0085stats",
  // Paths that become "//evil.example" once resolved.
  "/.//evil.example",
  "/a/..//evil.example",
  "/%2e//evil.example",
])("rejects %j", (value) => {
  expect(safeNextPath(value)).toBeNull();
});

it.each(["/login", "/login/", "/login?next=/login", "/login#a", "/a/../login"])(
  "never leads back to the sign-in page (%s)",
  (path) => {
    expect(safeNextPath(path)).toBeNull();
  },
);

it("builds the URL of the sign-in page", () => {
  expect(loginUrl()).toBe("/login");
  expect(loginUrl(null, "register")).toBe("/login?mode=register");
  expect(loginUrl("/admin/stats")).toBe("/login?next=/admin/stats");
  expect(loginUrl("/admin/stats", "register")).toBe(
    "/login?mode=register&next=/admin/stats",
  );
});

it("keeps the query of the next page inside the parameter", () => {
  const next = "/dashboard?tab=qr&mode=register#a";
  const params = new URL(loginUrl(next), "http://localhost").searchParams;
  expect(params.get("next")).toBe(next);
  expect(params.get("mode")).toBeNull();
});
