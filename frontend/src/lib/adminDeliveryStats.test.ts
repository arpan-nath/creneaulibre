import { expect, it } from "vitest";
import {
  formatStatCount,
  formatStatPercent,
  formatStatSeconds,
} from "./adminDeliveryStats";

const normal = (text: string) => text.replace(/\s/g, " ");

it.each([
  [0, "fr", "0 %"],
  [40, "fr", "40 %"],
  [66.7, "fr", "66,7 %"],
  [33.36, "fr", "33,4 %"],
  [99.96, "fr", "100 %"],
  [0, "en", "0%"],
  [1, "en", "1%"],
  [90, "en", "90%"],
  [66.7, "en", "66.7%"],
  [33.34, "en", "33.3%"],
] as const)("formats the percentage %s (%s)", (value, lang, expected) => {
  expect(normal(formatStatPercent(value, lang))).toBe(expected);
});

it.each([
  [0, "fr", "0 s"],
  [11000, "fr", "11 s"],
  [20900, "fr", "20,9 s"],
  [20960, "fr", "21 s"],
  [1250, "en", "1.3 s"],
  [1500, "en", "1.5 s"],
  [20900, "en", "20.9 s"],
] as const)("converts %s ms to seconds (%s)", (value, lang, expected) => {
  expect(normal(formatStatSeconds(value, lang))).toBe(expected);
});

it.each(["fr", "en"] as const)("shows a dash for null values (%s)", (lang) => {
  expect(formatStatPercent(null, lang)).toBe("—");
  expect(formatStatSeconds(null, lang)).toBe("—");
  expect(formatStatCount(null, lang)).toBe("—");
  expect(formatStatCount(0, lang)).toBe("0");
});

it("formats counts for the language", () => {
  expect(normal(formatStatCount(1234, "fr"))).toBe("1 234");
  expect(formatStatCount(1234, "en")).toBe("1,234");
});
