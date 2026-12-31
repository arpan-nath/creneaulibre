import { describe, expect, it } from "vitest";
import { isPatientEmail, normalizePhone } from "./validation";

describe("normalizePhone", () => {
  it.each([
    ["514 555-0199", "+15145550199"],
    ["(514) 555-0199", "+15145550199"],
    ["15145550199", "+15145550199"],
    ["+15145550199", "+15145550199"],
    ["+1 (514) 555-0199", "+15145550199"],
    // Only the first digit of each group is restricted.
    ["201 200-0199", "+12012000199"],
    // Dashes and spaces of any kind, as pasted from a document.
    ["514\u2013555\u20130199", "+15145550199"],
    ["514\u2011555\u20140199", "+15145550199"],
    ["(514)\u00a0555\u202f0199", "+15145550199"],
    ["514.555.0199", "+15145550199"],
    // International numbers have 8 to 15 digits.
    ["+29012345", "+29012345"],
    ["+491234567890123", "+491234567890123"],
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
    "+15140550199",
    "+10145550199",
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
    "514/555-0199",
    // Minus sign, which is not a dash.
    "514\u2212555\u22120199",
    "+2901234",
    "+4912345678901234",
  ])("rejects %j", (value) => {
    expect(normalizePhone(value)).toBeNull();
  });
});

describe("isPatientEmail", () => {
  const LOCAL = "a".repeat(255 - "@example.com".length);

  it.each([
    "marie@example.com",
    "Marie.Roy+rdv@mail.example.co.uk",
    "andré@exemple.québec",
    `${LOCAL}@example.com`,
  ])("accepts %s", (value) => {
    expect(isPatientEmail(value)).toBe(true);
  });

  it.each([
    "",
    "marie",
    "name@example",
    "@example.com",
    "marie@@example.com",
    "marie@example..com",
    "marie@.example.com",
    "marie@example.com.",
    "marie roy@example.com",
    "marie\u00a0roy@example.com",
    // Zero-width space, often pasted by accident.
    "marie\u200b@example.com",
    `a${LOCAL}@example.com`,
  ])("rejects %j", (value) => {
    expect(isPatientEmail(value)).toBe(false);
  });
});
