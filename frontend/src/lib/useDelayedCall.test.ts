import { act, renderHook } from "@testing-library/react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { useDelayedCall } from "./useDelayedCall";

// Tested apart from the dashboard, which also keeps the longest delay by itself.
beforeEach(() => {
  vi.useFakeTimers();
});

afterEach(() => {
  vi.useRealTimers();
});

function setup() {
  const call = vi.fn();
  const { result } = renderHook(() => useDelayedCall(call));
  return {
    call,
    schedule: (...delays: number[]) =>
      act(() => delays.forEach((ms) => result.current.schedule(ms))),
  };
}

const advance = (ms: number) => act(() => vi.advanceTimersByTime(ms));

it("keeps the time left when scheduled again for less", () => {
  const { call, schedule } = setup();
  schedule(10_000);
  advance(1_000);
  schedule(2_000);
  advance(8_999);
  expect(call).not.toHaveBeenCalled();
  advance(1);
  expect(call).toHaveBeenCalledTimes(1);
  advance(60_000);
  expect(call).toHaveBeenCalledTimes(1);
});

it("waits longer when scheduled again for more than the time left", () => {
  const { call, schedule } = setup();
  schedule(2_000);
  advance(1_000);
  schedule(10_000);
  advance(9_999);
  expect(call).not.toHaveBeenCalled();
  advance(1);
  expect(call).toHaveBeenCalledTimes(1);
});

it("keeps the longest of two delays scheduled before the timer starts", () => {
  const { call, schedule } = setup();
  schedule(10_000, 2_000);
  advance(9_999);
  expect(call).not.toHaveBeenCalled();
  advance(1);
  expect(call).toHaveBeenCalledTimes(1);
});
