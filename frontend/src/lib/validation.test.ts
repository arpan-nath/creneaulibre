import { describe, expect, it } from "vitest";
import { normalizePhone } from "./validation";

describe("normalizePhone", () => {
  it.each([
    ["514 555-0199", "+15145550199"],
    ["(514) 555-0199", "+15145550199"],
    ["15145550199", "+15145550199"],
    ["+15145550199", "+15145550199"],
    ["+1 (514) 555-0199", "+15145550199"],
    // Only the first digit of each group is restricted.
    ["201 200-0199", "+12012000199"],
    ["+33 1 23 45 67 89", "+33123456789"],
    ["+44 20 7946 0958", "+442079460958"],
  ])("accepts %s", (value, expected) => {
    expect(normalizePhone(value)).toBe(expected);
  });

  it.each([
    // Central office code.
    "514 055-0199",
    "514 155-0199",
    "+1 (514) 055-0199",
    "+1 514 155-0199",
    "15140550199",
    "15141550199",
    // Area code.
    "014 555-0199",
    "114 555-0199",
    "+1 014 555-0199",
    "+1 114 555-0199",
    "10145550199",
    "11145550199",
    // Neither North American nor international.
    "",
    "555-0199",
    "01 23 45 67 89",
    "+0 514 555-0199",
    "514 555-0199 poste 12",
  ])("rejects %j", (value) => {
    expect(normalizePhone(value)).toBeNull();
  });
});
