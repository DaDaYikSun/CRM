import { describe, expect, it } from "vitest";
import type { TrendWeek } from "@/lib/api/dashboard";
import { MAX_AXIS_LABELS, axisLabelIndexes, hasTrendData, linePath, pointName, xOf, yOf } from "./trendChart";

describe("x축 글자 건너뛰기 (#380)", () => {
  it("상한 이하면 모든 주에 글자", () => {
    expect(axisLabelIndexes(5)).toEqual([0, 1, 2, 3, 4]);
    expect(axisLabelIndexes(MAX_AXIS_LABELS)).toHaveLength(MAX_AXIS_LABELS);
    expect(axisLabelIndexes(0)).toEqual([]);
  });

  it("54주(+끝 점)처럼 길면 같은 간격으로 건너뛰고 첫 점 · 마지막 점은 늘 넣는다", () => {
    const idx = axisLabelIndexes(55);
    expect(idx).toEqual([0, 5, 10, 15, 20, 25, 30, 35, 40, 45, 50, 54]);
    expect(idx.length).toBeLessThanOrEqual(MAX_AXIS_LABELS);
  });

  it("마지막 점이 앞 글자와 너무 붙으면 앞 글자를 뺀다", () => {
    // 57개: 간격 6 → …48, 54 다음 56은 54와 2칸(간격의 반보다 가까움)이라 54를 뺀다
    expect(axisLabelIndexes(57)).toEqual([0, 6, 12, 18, 24, 30, 36, 42, 48, 56]);
  });
});

const box = { width: 100, height: 100, pad: 10 };
const empty = { early: 0, late0to7: 0, late8plus: 0, missed: 0 };
const ratio = (rate: number | null, n = 0, d = 0) => ({ rate, numerator: n, denominator: d });
const week = (d: number): TrendWeek => ({
  weekStart: "2026-11-02",
  vaccineRevisit: ratio(d ? 1 : null, d, d),
  groomingRevisit: ratio(null),
  vaccineMiss: ratio(d ? 0 : null, 0, d),
});

describe("재방문율 추이 좌표 (FR-DASH-007, #185)", () => {
  it("x는 양 끝 여백 사이에 고르게, 한 점이면 가운데", () => {
    expect(xOf(0, 3, box)).toBe(10);
    expect(xOf(2, 3, box)).toBe(90);
    expect(xOf(0, 1, box)).toBe(50);
  });

  it("y는 100%가 위, 0%가 아래", () => {
    expect(yOf(1, box)).toBe(10);
    expect(yOf(0, box)).toBe(90);
  });

  it("대상이 없는 주(null)에서 선을 끊는다", () => {
    expect(linePath([1, 0.5, null, 0], box)).toBe("M10.0,10.0 L36.7,50.0 M90.0,90.0");
    expect(linePath([null, null], box)).toBe("");
  });

  it("첫 점 이름은 기간 시작일, 나머지는 그 주 월요일 (#323)", () => {
    const weeks = [
      { ...week(0), weekStart: "2026-10-26" },
      { ...week(0), weekStart: "2026-11-02" },
    ];
    expect(pointName(weeks, 0, "2026-11-01")).toBe("2026-11-01");
    expect(pointName(weeks, 1, "2026-11-01")).toBe("2026-11-02");
  });

  it("기록이 하나도 없으면 빈 상태", () => {
    expect(hasTrendData([week(0), week(0)], { vaccine: empty, grooming: empty })).toBe(false);
    expect(hasTrendData([week(0), week(3)], { vaccine: empty, grooming: empty })).toBe(true);
    expect(hasTrendData([], { vaccine: { ...empty, missed: 1 }, grooming: empty })).toBe(true);
  });
});
