import { describe, expect, it } from "vitest";
import type { ReservationLine } from "@/lib/api/reservation";
import { countMine, groomingTimes, todaySummary } from "./todayReservations";

function line(over: Partial<ReservationLine>): ReservationLine {
  return {
    reservationId: 1, petId: 1, petName: "보리", guardianName: null, phoneLast4: "1234", serviceType: "GROOMING",
    vaccineTypes: [], reservedOn: "2026-12-10", startTime: "10:00", endTime: "11:00", groomer: { staffId: 7, name: "미용사" },
    status: "BOOKED", memo: null, fromContact: null, ...over,
  };
}

describe("오늘 예약 (#437)", () => {
  const lines = [
    line({ reservationId: 1, petId: 1 }),
    line({ reservationId: 2, petId: 2, status: "VISITED", startTime: "09:00" }),
    line({ reservationId: 3, petId: 3, status: "CANCELED" }),
    line({ reservationId: 4, petId: 4, status: "CANCELED_SAME_DAY" }),
    line({ reservationId: 5, petId: 5, status: "NO_SHOW" }),
    line({ reservationId: 6, petId: 6, groomer: { staffId: 8, name: "다른" } }),
    line({ reservationId: 7, petId: 7, groomer: null }),
    line({ reservationId: 8, petId: 8, serviceType: "VACCINE", groomer: null }),
  ];

  it("내 예약은 내가 담당인 취소 아닌 미용 예약만 센다", () => {
    expect(countMine(lines, 7)).toBe(3); // 1 · 2 · 5
  });

  it("대시보드 숫자는 취소를 빼고 노쇼는 따로 센다", () => {
    expect(todaySummary(lines)).toEqual({ booked: 6, noShow: 1 });
    expect(todaySummary([])).toEqual({ booked: 0, noShow: 0 });
  });

  it("미용 줄 배지는 아이별 가장 이른 미용 예약 시각이다", () => {
    const times = groomingTimes([line({ petId: 1, startTime: "10:00" }), line({ petId: 1, startTime: "14:00" }), ...lines.slice(2, 4), line({ petId: 8, serviceType: "VACCINE", groomer: null })]);
    expect(times.get(1)).toBe("10:00");
    expect(times.has(3)).toBe(false); // 취소
    expect(times.has(8)).toBe(false); // 접종
  });
});
