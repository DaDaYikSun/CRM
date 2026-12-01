import { describe, expect, it } from "vitest";
import { customPeriodError, msUntilKstMidnight, presetPeriod, PERIOD_INVALID, weekSpan } from "./period";

describe("대시보드 기간 (FR-DASH-005, #176)", () => {
  it("이번 달은 1일부터 말일까지 (일찍 완료된 주기를 세려고, PR #255)", () => {
    expect(presetPeriod("month", "2026-11-27")).toEqual({ from: "2026-11-01", to: "2026-11-30" });
    expect(presetPeriod("month", "2028-02-10")).toEqual({ from: "2028-02-01", to: "2028-02-29" });
  });

  it("지난 3개월은 이번 달을 넣어 두 달 전 1일부터 이번 달 말일까지", () => {
    expect(presetPeriod("quarter", "2026-11-27")).toEqual({ from: "2026-09-01", to: "2026-11-30" });
  });

  it("지난 3개월이 해를 넘어간다", () => {
    expect(presetPeriod("quarter", "2027-01-05")).toEqual({ from: "2026-11-01", to: "2027-01-31" });
    expect(presetPeriod("quarter", "2027-02-28")).toEqual({ from: "2026-12-01", to: "2027-02-28" });
  });

  it("직접 선택: 비었거나 시작 > 끝이거나 오늘 뒤면 막고, 원인 칸에 붙인다", () => {
    const today = "2026-11-27";
    const err = (field: "from" | "to") => ({ field, message: PERIOD_INVALID });
    expect(customPeriodError({ from: "", to: "2026-11-01" }, today)).toEqual(err("from"));
    expect(customPeriodError({ from: "2026-11-01", to: "" }, today)).toEqual(err("to"));
    expect(customPeriodError({ from: "2026-11-10", to: "2026-11-01" }, today)).toEqual(err("from"));
    expect(customPeriodError({ from: "2026-11-01", to: "2026-11-28" }, today)).toEqual(err("to"));
    expect(customPeriodError({ from: "2026-06-01", to: "2026-11-27" }, today)).toBeNull();
    expect(customPeriodError({ from: "2026-11-27", to: "2026-11-27" }, today)).toBeNull();
  });

  it("54주를 넘는 기간은 시작일 칸에서 막고, 1년 전 오늘 ~ 오늘은 고를 수 있다 (정책 7-3 #328 4번, #323)", () => {
    expect(weekSpan("2026-11-01", "2026-11-27")).toBe(5); // 11-01(일)은 10-26 주
    expect(weekSpan("2025-11-24", "2026-12-06")).toBe(54);
    expect(weekSpan("2025-11-24", "2026-12-07")).toBe(55);
    // 1년 전 오늘(목) ~ 오늘(목)이 54주가 되는 경우
    expect(weekSpan("2025-12-01", "2026-12-01")).toBeLessThanOrEqual(54);
    expect(customPeriodError({ from: "2025-12-01", to: "2026-12-01" }, "2026-12-01")).toBeNull();
    expect(customPeriodError({ from: "2025-11-23", to: "2026-12-01" }, "2026-12-01")).toEqual({ field: "from", message: PERIOD_INVALID });
    expect(customPeriodError({ from: "0001-01-01", to: "2026-12-01" }, "2026-12-01")).toEqual({ field: "from", message: PERIOD_INVALID });
  });

  it("다음 한국 자정까지 남은 시간 (날짜 칸 max를 새 날짜로 바꾸는 때)", () => {
    expect(msUntilKstMidnight(Date.UTC(2026, 10, 27, 14, 59, 0))).toBe(60_000); // 한국 23:59
    expect(msUntilKstMidnight(Date.UTC(2026, 10, 27, 15, 0, 0))).toBe(86_400_000); // 한국 00:00
  });
});
