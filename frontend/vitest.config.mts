import { fileURLToPath } from "node:url";
import react from "@vitejs/plugin-react";
import { defineConfig } from "vitest/config";

export default defineConfig({
  plugins: [react()],
  resolve: {
    alias: { "@": fileURLToPath(new URL("./src", import.meta.url)) },
  },
  test: {
    environment: "jsdom",
    include: ["src/**/*.test.{ts,tsx}"],
    setupFiles: ["./vitest.setup.ts"],
    reporters: [
      "default",
      // Setting the reporters drops the one that Vitest adds by itself in GitHub Actions.
      ...(process.env.GITHUB_ACTIONS === "true" ? ["github-actions"] : []),
      // Read by scripts/check-no-skipped-tests.sh. The directory is ignored by Git.
      ["json", { outputFile: "coverage/vitest.json" }],
    ],
  },
});
