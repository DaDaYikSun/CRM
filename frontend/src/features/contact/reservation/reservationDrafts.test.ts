import { describe, expect, it } from "vitest";
import type { PanelItem } from "@/lib/api/contact";
import { bookedGroups, hasIncompleteReservation, staleReservationKeys, toReservationDrafts } from "./reservationDrafts";

const item = (scheduleId: number, serviceType: "VACCINE" | "GROOMING"): PanelItem => ({
  scheduleId,
  serviceType,
  vaccineTypeName: serviceType === "VACCINE" ? "종합백신" : null,
  dueDate: "2026-12-01",
  missed: false,
  noAnswerCount: 0,
  nextContactDate: null,
});

const pets = [
  { petId: 1, name: "보리", items: [item(101, "VACCINE"), item(102, "VACCINE"), item(103, "GROOMING")] },
  { petId: 2, name: "초코", items: [item(201, "VACCINE")] },
];

describe("bookedGroups (아이 × 서비스마다 예약 하나, POL-RSV-014)", () => {
  it("같은 아이의 접종 항목 둘은 한 묶음, '예약함'이 아닌 항목은 뺀다", () => {
    const groups = bookedGroups(pets, { 101: "BOOKED", 102: "BOOKED", 103: "BOOKED", 201: "NO_ANSWER" });
    expect(groups.map((g) => [g.key, g.scheduleIds])).toEqual([
      ["1:VACCINE", [101, 102]],
      ["1:GROOMING", [103]],
    ]);
  });
});

describe("toReservationDrafts · hasIncompleteReservation (POL-RSV-011)", () => {
  const groups = bookedGroups(pets, { 101: "BOOKED", 103: "BOOKED" });
  it("비워 두면 예약 없이 '예약함'만 (본문 빈 목록)", () => {
    expect(toReservationDrafts(groups, {})).toEqual([]);
    expect(hasIncompleteReservation(groups, {})).toBe(false);
  });
  it("날짜 · 시간을 고른 묶음만 보내고, 미용만 담당 미용사를 싣는다", () => {
    const drafts = toReservationDrafts(groups, {
      "1:VACCINE": { reservedOn: "2026-12-09", startTime: "10:30", groomerStaffId: "5" },
      "1:GROOMING": { reservedOn: "2026-12-09", startTime: "11:00", groomerStaffId: "5" },
    });
    expect(drafts.map((d) => [d.serviceType, d.groomerStaffId])).toEqual([
      ["VACCINE", null],
      ["GROOMING", 5],
    ]);
  });
  it("날짜만 고르고 시간을 비우면 저장을 막는다", () => {
    expect(hasIncompleteReservation(groups, { "1:VACCINE": { reservedOn: "2026-12-09", startTime: "", groomerStaffId: "" } })).toBe(true);
  });
});

describe("staleReservationKeys (고른 뒤 지난 시각, POL-RSV-021)", () => {
  const g = [{ key: "1:GROOMING", petId: 1, petName: "보리", serviceType: "GROOMING" as const, scheduleIds: [5] }];
  const at = (reservedOn: string, startTime: string) => ({ "1:GROOMING": { reservedOn, startTime, groomerStaffId: "" } });
  it("오늘 지금 이전 · 같은 시각은 지난 것, 뒤 시각과 다른 날은 아니다", () => {
    expect(staleReservationKeys(g, at("2026-12-02", "10:30"), "2026-12-02", "10:31")).toEqual(["1:GROOMING"]);
    expect(staleReservationKeys(g, at("2026-12-02", "10:30"), "2026-12-02", "10:30")).toEqual(["1:GROOMING"]);
    expect(staleReservationKeys(g, at("2026-12-02", "11:00"), "2026-12-02", "10:31")).toEqual([]);
    expect(staleReservationKeys(g, at("2026-12-03", "09:00"), "2026-12-02", "10:31")).toEqual([]);
    expect(staleReservationKeys(g, at("", ""), "2026-12-02", "10:31")).toEqual([]);
    // 자정을 넘기면 어제 칸도 지난 것
    expect(staleReservationKeys(g, at("2026-12-01", "23:30"), "2026-12-02", "00:05")).toEqual(["1:GROOMING"]);
  });
});
