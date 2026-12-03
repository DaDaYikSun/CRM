import { describe, expect, it } from "vitest";
import { needsNoShowCheck, type ReservationStatus } from "./noShow";

const r = (status: ReservationStatus, reservedOn = "2026-12-03", startTime = "10:00") => ({ status, reservedOn, startTime });

describe("needsNoShowCheck (POL-RSV-010)", () => {
  it("'예약됨' 10:00 예약은 10:30부터 확인 필요", () => {
    expect(needsNoShowCheck(r("BOOKED"), "2026-12-03", "10:29")).toBe(false);
    expect(needsNoShowCheck(r("BOOKED"), "2026-12-03", "10:30")).toBe(true);
  });
  it("지난 날짜의 '예약됨'은 확인 필요, 앞으로의 예약은 아니다", () => {
    expect(needsNoShowCheck(r("BOOKED", "2026-12-02", "18:30"), "2026-12-03", "09:00")).toBe(true);
    expect(needsNoShowCheck(r("BOOKED", "2026-12-04"), "2026-12-03", "23:00")).toBe(false);
  });
  it("자정을 넘겨도 시작 + 30분을 날짜까지 합쳐 센다 (PR #461 리뷰)", () => {
    const late = { status: "BOOKED" as const, reservedOn: "2026-12-03", startTime: "23:50" };
    expect(needsNoShowCheck(late, "2026-12-04", "00:00")).toBe(false);
    expect(needsNoShowCheck(late, "2026-12-04", "00:19")).toBe(false);
    expect(needsNoShowCheck(late, "2026-12-04", "00:20")).toBe(true);
  });
    it("취소 · 당일 취소 · 노쇼 · 방문함은 보이지 않는다", () => {
    for (const s of ["VISITED", "CANCELED", "CANCELED_SAME_DAY", "NO_SHOW"] as const) {
      expect(needsNoShowCheck(r(s), "2026-12-03", "12:00")).toBe(false);
    }
  });
});
