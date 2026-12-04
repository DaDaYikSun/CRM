import { describe, expect, it } from "vitest";
import type { ReservationMetrics } from "@/lib/api/dashboard";
import { reservationCells, shareTexts } from "./reservationMetrics";

const ratio = (n: number, d: number) => ({ rate: d ? n / d : null, numerator: n, denominator: d });
const metrics = (v: number, n: number, c: number): ReservationMetrics => {
  const d = v + n + c;
  return { from: "2026-12-01", to: "2026-12-31", visitRate: ratio(v, d), noShowRate: ratio(n, d), sameDayCancelRate: ratio(c, d) };
};

describe("예약 지표 (정책 2-10)", () => {
  it("세 비율의 합이 100%다", () => {
    expect(shareTexts([1, 1, 1])).toEqual(["33.4%", "33.3%", "33.3%"]);
    expect(shareTexts([6, 3, 1])).toEqual(["60%", "30%", "10%"]);
  });

  it("분모가 0이면 비율은 비우고 숫자는 보인다", () => {
    expect(reservationCells(metrics(0, 0, 0)).map((c) => [c.value, c.detail])).toEqual([
      [null, "0 / 0"],
      [null, "0 / 0"],
      [null, "0 / 0"],
    ]);
  });

  it("분자 / 분모를 함께 보인다", () => {
    const cells = reservationCells(metrics(8, 1, 1));
    expect(cells.map((c) => c.label)).toEqual(["예약 → 방문 전환율", "노쇼율", "당일 취소율"]);
    expect(cells[0]).toMatchObject({ value: "80%", detail: "8 / 10" });
  });
});
