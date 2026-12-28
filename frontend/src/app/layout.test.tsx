import { expect, it } from "vitest";
import { viewport } from "./layout";

it("covers the whole screen, keeping the other viewport defaults of Next", () => {
  expect(viewport).toEqual({ viewportFit: "cover" });
});
