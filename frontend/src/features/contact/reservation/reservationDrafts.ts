// 연락 패널 '예약함' → 예약 본문 만들기 (#434, POL-RSV-011 · 014). 화면 그리기와 떼어 테스트한다.
// 예약은 아이 × 서비스마다 하나: 같은 아이의 접종 항목 여러 개는 한 방문이라 예약 하나로 묶는다 (POL-RSV-014).
import type { ContactResult, PanelItem } from "@/lib/api/contact";
import type { ReservationDraft } from "@/lib/api/reservation";

export interface BookedGroup {
  key: string; // `${petId}:${serviceType}`
  petId: number;
  petName: string;
  serviceType: "VACCINE" | "GROOMING";
  scheduleIds: number[];
}

/** 화면에서 고른 예약 칸 값. 비우면 예약 없이 '예약함'만 저장한다 */
export interface ReservationInput {
  reservedOn: string;
  startTime: string;
  groomerStaffId: string; // "" = 미정 (POL-RSV-008)
}

export const EMPTY_RESERVATION: ReservationInput = { reservedOn: "", startTime: "", groomerStaffId: "" };

/** '예약함'을 고른 항목을 아이 × 서비스로 묶는다. 패널 순서를 지킨다 */
export function bookedGroups(
  pets: { petId: number; name: string; items: PanelItem[] }[],
  results: Record<number, ContactResult | undefined>,
): BookedGroup[] {
  const groups: BookedGroup[] = [];
  for (const pet of pets) {
    for (const item of pet.items) {
      if (results[item.scheduleId] !== "BOOKED") continue;
      const key = `${pet.petId}:${item.serviceType}`;
      const found = groups.find((g) => g.key === key);
      if (found) found.scheduleIds.push(item.scheduleId);
      else groups.push({ key, petId: pet.petId, petName: pet.name, serviceType: item.serviceType, scheduleIds: [item.scheduleId] });
    }
  }
  return groups;
}

/** 날짜만 고르고 시간을 안 고른 것처럼 반만 채운 예약이 있으면 저장을 막는다 */
export function hasIncompleteReservation(groups: BookedGroup[], inputs: Record<string, ReservationInput>): boolean {
  return groups.some((g) => {
    const v = inputs[g.key] ?? EMPTY_RESERVATION;
    return (v.reservedOn === "") !== (v.startTime === "");
  });
}

/** 날짜 · 시간을 다 고른 묶음만 저장 본문으로. 미용이 아니면 담당 미용사는 보내지 않는다 */
export function toReservationDrafts(groups: BookedGroup[], inputs: Record<string, ReservationInput>): ReservationDraft[] {
  return groups.flatMap((g) => {
    const v = inputs[g.key];
    if (!v || v.reservedOn === "" || v.startTime === "") return [];
    return [
      {
        petId: g.petId,
        serviceType: g.serviceType,
        scheduleIds: g.scheduleIds,
        reservedOn: v.reservedOn,
        startTime: v.startTime,
        groomerStaffId: g.serviceType === "GROOMING" && v.groomerStaffId !== "" ? Number(v.groomerStaffId) : null,
        memo: "",
      },
    ];
  });
}

/**
 * 고른 뒤 시간이 지나 오늘 지난 시각이 된 예약 칸 (PR #466 CodeRabbit 리뷰, POL-RSV-021). 보내면 서버가 거절하고
 * 연락 기록까지 되돌리므로, 저장 전에 그 시간을 비우고 다시 고르게 한다
 */
export function staleReservationKeys(
  groups: BookedGroup[],
  inputs: Record<string, ReservationInput>,
  today: string,
  nowHhmm: string,
): string[] {
  return groups
    .filter((g) => {
      const v = inputs[g.key];
      if (v === undefined || v.reservedOn === "" || v.startTime === "") return false;
      // 패널을 연 채 자정을 넘기면 어제 날짜 칸도 지났다 (PR #487 CodeRabbit 리뷰)
      return v.reservedOn < today || (v.reservedOn === today && v.startTime <= nowHhmm);
    })
    .map((g) => g.key);
}
