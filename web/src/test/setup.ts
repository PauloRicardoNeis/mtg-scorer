import "@testing-library/jest-dom/vitest";
import { cleanup } from "@testing-library/react";
import fc from "fast-check";
import { afterEach, vi } from "vitest";
import { navigation } from "./navigation";

// Property tests (*.properties.test.ts) run a small budget on pull requests; the weekly
// lane raises it with FAST_CHECK_NUM_RUNS.
fc.configureGlobal({ numRuns: Number(process.env.FAST_CHECK_NUM_RUNS ?? 100) });

vi.mock("next/navigation", async () => {
  const { navigation } = await import("./navigation");
  return {
    useRouter: navigation.useRouter,
    usePathname: navigation.usePathname,
    useSearchParams: navigation.useSearchParams,
  };
});

afterEach(() => {
  cleanup();
  navigation.resetPathname();
  // Node-environment suites (server-only modules) have no window.
  if (typeof window !== "undefined") window.history.replaceState(null, "", "/");
});
