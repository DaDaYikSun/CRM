import { describe, expect, it } from "vitest";
import type { ReservationLine } from "@/lib/api/reservation";
import { weekOf } from "@/lib/utils/date";
import { blockLabel, byDay, dayLabel, gridRange, groupsOf, placeDay, weekDays } from "./reservationView";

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

describe("placeDay · gridRange (시간 격자, #604)", () => {
  const at = (id: number, startTime: string, endTime: string) => line({ reservationId: id, startTime, endTime });

  it("겹치지 않으면 한 줄, 위치 · 높이는 격자 맨 위부터 분", () => {
    const p = placeDay([at(1, "10:00", "10:30"), at(2, "10:30", "11:00")], 600);
    expect(p.map((x) => [x.line.reservationId, x.top, x.height, x.lane, x.lanes])).toEqual([
      [1, 0, 30, 0, 1],
      [2, 30, 30, 0, 1],
    ]);
  });

  it("겹치면 나란히 놓고, 같은 묶음은 같은 줄 수로 나눈다. 빈 줄은 다시 쓴다", () => {
    // 1: 10:00~12:00 (미용 2시간), 2: 10:00~10:30, 3: 10:30~11:00 → 2 · 3은 같은 두 번째 줄
    const p = placeDay([at(2, "10:00", "10:30"), at(1, "10:00", "12:00"), at(3, "10:30", "11:00"), at(4, "13:00", "13:30")], 600);
    const byId = Object.fromEntries(p.map((x) => [x.line.reservationId, [x.lane, x.lanes]]));
    expect(byId).toEqual({ 1: [0, 2], 2: [1, 2], 3: [1, 2], 4: [0, 1] });
    // 묶음 번호: 1 · 2 · 3은 한 묶음, 4는 다음 묶음
    expect(p.map((x) => [x.line.reservationId, x.group])).toEqual([[1, 0], [2, 0], [3, 0], [4, 1]]);
    // 묶음별: 맨 앞(대표)은 가장 이른 · 긴 예약, 2건 이상 묶음은 화면이 '외 N건'으로 접는다
    expect(groupsOf(p).map((g) => g.map((x) => x.line.reservationId))).toEqual([[1, 2, 3], [4]]);
  });

  it("세로 범위는 영업시간에 그 밖 예약까지, 정시로 넓힌다", () => {
    expect(gridRange("10:00", "19:00", [])).toEqual({ start: 600, end: 1140 });
    expect(gridRange("10:00", "19:00", [at(1, "09:30", "10:00"), at(2, "18:30", "19:20")])).toEqual({ start: 540, end: 1200 });
  });
});
