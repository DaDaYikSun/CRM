// 예약(RSV) 계약 자리 (#434, 계약 제안 #427). 예약 API(#431)가 나오기 전까지 Fake 값으로 화면을 만든다.
// shortcut: RESERVATION_API_READY가 false인 동안 연락 패널은 예약 칸을 보이지 않고 저장 본문도 지금과 같다.
//           #430 · #431이 머지되면 true로 바꾸고 fetch* 함수를 실제 API(GET /api/options/reservation-settings · groomers)로 바꾼다.

/** 예약 API가 준비됐는지. false면 연락 패널은 지금처럼 '예약함'만 저장한다 (POL-RSV-011) */
export const RESERVATION_API_READY = false;

/** 예약 설정값 (POL-RSV-004 · 006 · 007, 정책 6장 기본값). 쉬는 요일은 0 = 일요일 */
export interface ReservationSettings {
  openTime: string; // "10:00"
  closeTime: string; // "19:00"
  closedWeekdays: number[];
  vaccineMinutes: number;
  /** 접종 한 칸에 받는 아이 수 */
  vaccinePerSlot: number;
}

export interface Groomer {
  staffId: number;
  name: string;
}

/** 연락 저장 본문의 예약 한 건: 아이 × 서비스마다 하나 (계약 제안 #427 보충) */
export interface ReservationDraft {
  petId: number;
  serviceType: "VACCINE" | "GROOMING";
  scheduleIds: number[];
  reservedOn: string; // YYYY-MM-DD
  startTime: string; // HH:mm
  groomerStaffId: number | null; // null = 미정 (POL-RSV-008)
  memo: string;
}

/** Fake: 정책 6장 기본값 (10:00~19:00, 일요일 휴무, 접종 30분, 한 칸 2마리) */
export function fetchReservationSettings(): Promise<ReservationSettings> {
  return Promise.resolve({ openTime: "10:00", closeTime: "19:00", closedWeekdays: [0], vaccineMinutes: 30, vaccinePerSlot: 2 });
}

/** Fake: 활성 미용사 목록. 실제는 GET /api/options/groomers [제안] */
export function fetchGroomers(): Promise<Groomer[]> {
  return Promise.resolve([]);
}
