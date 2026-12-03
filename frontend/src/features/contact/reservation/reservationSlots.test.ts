import { describe, expect, it } from "vitest";
import { toSettings, type ReservationSettings } from "@/lib/api/reservation";
import { availableStarts, isBookableDate, plusMonths, slotStarts } from "./reservationSlots";

// 정책 6장 기본값 (POL-RSV-004 · 006 · 007)
const settings: ReservationSettings = {
  openTime: "10:00",
  closeTime: "19:00",
  closedWeekdays: [0],
  vaccineMinutes: 30,
  groomMinutes: { SHORT: 60, MEDIUM: 60, LONG: 120, CURLY: 120 },
  vaccinePerSlot: 2,
};

describe("slotStarts (30분 칸, POL-RSV-005)", () => {
  it("접종 30분이면 10:00 ~ 18:30 칸 18개", () => {
    const s = slotStarts(settings, 30);
    expect(s[0]).toBe("10:00");
    expect(s.at(-1)).toBe("18:30");
    expect(s).toHaveLength(18);
  });
  it("미용 2시간이면 닫는 시각을 넘는 칸은 뺀다 (마지막 17:00)", () => {
    expect(slotStarts(settings, 120).at(-1)).toBe("17:00");
  });
});

describe("isBookableDate (POL-RSV-004 · 021)", () => {
  it("오늘 ~ 2개월 뒤만, 일요일은 안 된다", () => {
    expect(isBookableDate("2026-12-03", "2026-12-03", settings)).toBe(true); // 목요일
    expect(isBookableDate("2026-12-02", "2026-12-03", settings)).toBe(false); // 지난 날
    expect(isBookableDate("2026-12-06", "2026-12-03", settings)).toBe(false); // 일요일
    expect(isBookableDate("2027-02-03", "2026-12-03", settings)).toBe(true); // 2개월 뒤 당일
    expect(isBookableDate("2027-02-04", "2026-12-03", settings)).toBe(false);
  });
  it("2개월 뒤가 그달에 없는 날이면 그달 마지막 날 (12/31 → 2/28)", () => {
    expect(plusMonths("2026-12-31", 2)).toBe("2027-02-28");
  });
});

describe("availableStarts (지난 시간 막기)", () => {
  it("오늘은 지금보다 늦은 칸만, 다른 날은 전부", () => {
    expect(availableStarts("2026-12-03", "2026-12-03", "17:40", settings, 30)).toEqual(["18:00", "18:30"]);
    expect(availableStarts("2026-12-04", "2026-12-03", "17:40", settings, 30)).toHaveLength(18);
    expect(availableStarts("2026-12-06", "2026-12-03", "09:00", settings, 30)).toEqual([]);
  });
});

describe("toSettings (서버 쉬는 요일 'SUN' → 0)", () => {
  it("요일 이름을 숫자로 바꾼다", () => {
    expect(toSettings({ ...settings, closedWeekdays: ["SAT", "SUN"] }).closedWeekdays).toEqual([6, 0]);
  });
});
