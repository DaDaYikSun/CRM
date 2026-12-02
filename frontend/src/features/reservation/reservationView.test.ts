import { describe, expect, it } from "vitest";
import type { ReservationLine } from "@/lib/api/reservation";
import { blockLabel, byDay, dayLabel, weekDays, weekOf } from "./reservationView";

const line = (over: Partial<ReservationLine>): ReservationLine => ({
  reservationId: 1, petId: 12, petName: "체리", guardianName: "김보호", phoneLast4: "0000", serviceType: "VACCINE",
  vaccineTypes: [{ vaccineTypeId: 1, name: "종합백신" }, { vaccineTypeId: 4, name: "심장사상충" }],
  reservedOn: "2026-12-04", startTime: "10:30", endTime: "11:00", groomer: null, status: "BOOKED", memo: null,
  fromContact: false, ...over,
});

describe("weekOf · weekDays (월~일)", () => {
  it("목요일이면 그 주 월요일 ~ 일요일, 일요일이면 앞 월요일부터", () => {
    expect(weekOf("2026-12-03")).toEqual({ start: "2026-11-30", end: "2026-12-06" });
    expect(weekOf("2026-12-06")).toEqual({ start: "2026-11-30", end: "2026-12-06" });
    expect(weekDays("2026-12-03")).toHaveLength(7);
  });
});

describe("blockLabel (POL-RSV-015)", () => {
  it("접종은 종류를 함께, 미용은 '미용'", () => {
    expect(blockLabel(line({}))).toBe("체리 · 종합백신, 심장사상충");
    expect(blockLabel(line({ serviceType: "GROOMING", vaccineTypes: [], petName: "콩이" }))).toBe("콩이 · 미용");
  });
});

describe("byDay · dayLabel", () => {
  it("날짜별 시작 순으로 묶는다", () => {
    const map = byDay([line({ reservationId: 2, startTime: "11:00" }), line({ reservationId: 1, startTime: "10:00" })]);
    expect(map.get("2026-12-04")?.map((r) => r.reservationId)).toEqual([1, 2]);
    expect(dayLabel("2026-12-04")).toBe("12/4 (금)");
  });
});
