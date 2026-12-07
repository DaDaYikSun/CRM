// 예약(RSV) API (API 설계 3-2 · 3-11, #431 · #434). 공통 호출 함수만 쓴다.
import { api, type SaveOptions } from "./client";

/** 연락 패널 '예약함' 예약 칸을 켤지. 예약 API(#431)가 들어와 켠다 (#434). 문제가 생기면 false로 되돌리면 지금처럼 '예약함'만 저장 */
export const RESERVATION_API_READY = true;

/** 예약 설정값 (POL-RSV-004 · 006 · 007). 쉬는 요일은 0 = 일요일 */
export interface ReservationSettings {
  openTime: string; // "10:00"
  closeTime: string; // "19:00"
  closedWeekdays: number[];
  vaccineMinutes: number;
  /** 털 유형 code(SHORT · MEDIUM · LONG · CURLY)별 미용 걸리는 시간(분) */
  groomMinutes: Record<string, number>;
  /** 접종 한 칸에 받는 아이 수 */
  vaccinePerSlot: number;
}

export interface Groomer {
  staffId: number;
  name: string;
}

/** 연락 저장 본문의 예약 한 건: 아이 × 서비스마다 하나 (API 설계 3-6) */
export interface ReservationDraft {
  petId: number;
  serviceType: "VACCINE" | "GROOMING";
  scheduleIds: number[];
  reservedOn: string; // YYYY-MM-DD
  startTime: string; // HH:mm
  groomerStaffId: number | null; // null = 미정 (POL-RSV-008)
  memo: string;
}

const WEEKDAY_INDEX: Record<string, number> = { SUN: 0, MON: 1, TUE: 2, WED: 3, THU: 4, FRI: 5, SAT: 6 };

/** 서버는 쉬는 요일을 'SUN'처럼 준다. 화면은 Date.getUTCDay()와 같은 숫자로 쓴다 */
export type RawSettings = Omit<ReservationSettings, "closedWeekdays"> & { closedWeekdays: string[] };

export function toSettings(raw: RawSettings): ReservationSettings {
  return { ...raw, closedWeekdays: raw.closedWeekdays.map((d) => WEEKDAY_INDEX[d]).filter((n) => n !== undefined) };
}

/** GET /api/options/reservation-settings (모든 역할) */
export async function fetchReservationSettings(): Promise<ReservationSettings> {
  return toSettings(await api.get<RawSettings>("/api/options/reservation-settings"));
}

/** GET /api/options/groomers: 활성 미용사, 이름순 */
export function fetchGroomers(): Promise<Groomer[]> {
  return api.get<Groomer[]>("/api/options/groomers");
}

// ---------------------------------------------------------------- 예약표 · 예약 모달 (#433, API 설계 3-11)

export type ReservationStatus = "BOOKED" | "VISITED" | "CANCELED" | "CANCELED_SAME_DAY" | "NO_SHOW";

/** 예약표 한 줄. 미용사에게는 guardianName · fromContact가 null (POL-RSV-003, #432) */
export interface ReservationLine {
  reservationId: number;
  petId: number;
  petName: string;
  guardianName: string | null;
  phoneLast4: string;
  serviceType: "VACCINE" | "GROOMING";
  vaccineTypes: { vaccineTypeId: number; name: string }[];
  reservedOn: string; // YYYY-MM-DD
  startTime: string; // HH:mm
  endTime: string;
  groomer: Groomer | null;
  status: ReservationStatus;
  memo: string | null;
  fromContact: boolean | null;
}

/** POST · PATCH 입력. PATCH는 petId · serviceType을 읽지 않고 나머지를 모두 보낸다 */
export interface ReservationInput {
  petId: number;
  serviceType: "VACCINE" | "GROOMING";
  reservedOn: string;
  startTime: string;
  groomerStaffId: number | null;
  vaccineTypeIds: number[];
  memo: string | null;
}

export function getReservations(
  from: string,
  to: string,
  serviceType?: "VACCINE" | "GROOMING",
  vaccineTypeId?: number,
): Promise<ReservationLine[]> {
  const q = new URLSearchParams({ from, to });
  if (serviceType) q.set("serviceType", serviceType);
  if (vaccineTypeId) q.set("vaccineTypeId", String(vaccineTypeId));
  return api.get<ReservationLine[]>(`/api/reservations?${q.toString()}`);
}

export function createReservation(input: ReservationInput, idempotencyKey: string): Promise<{ reservationId: number; endTime: string }> {
  return api.post("/api/reservations", input, { idempotencyKey });
}

export function updateReservation(id: number, input: ReservationInput, idempotencyKey: string): Promise<{ reservationId: number; endTime: string }> {
  return api.patch(`/api/reservations/${id}`, input, { idempotencyKey });
}

export function cancelReservation(id: number, idempotencyKey: string): Promise<{ status: ReservationStatus }> {
  return api.post(`/api/reservations/${id}/cancel`, undefined, { idempotencyKey });
}

/** 노쇼 표시 → 다음 날 연락 대상 (POL-RSV-010, #436) */
/** 보호자의 노쇼 수 (POL-RSV-022, FR-RSV-012). 예약을 만들 때 경고에 쓴다. 데스크 · 관리자만 부른다 */
export function getGuardianNoShowCount(guardianId: number): Promise<{ count: number }> {
  return api.get<{ count: number }>(`/api/reservations/no-show-count?guardianId=${guardianId}`);
}

export function markNoShow(id: number, idempotencyKey: string): Promise<{ status: ReservationStatus; nextContactDate: string }> {
  return api.post(`/api/reservations/${id}/no-show`, undefined, { idempotencyKey });
}

// ---------------------------------------------------------------- B-03 예약 설정 (#439, FR-RSV-008)

/** 관리자 화면은 쉬는 요일을 서버 값('MON' ~ 'SUN') 그대로 쓴다 */
export function fetchRawReservationSettings(): Promise<RawSettings> {
  return api.get<RawSettings>("/api/options/reservation-settings");
}

/** PUT /api/admin/reservation-settings (관리자만). 바꾼 값만 저장하고 변경 이력에 남는다 */
export function saveReservationSettings(input: RawSettings, options?: SaveOptions): Promise<RawSettings> {
  return api.put<RawSettings>("/api/admin/reservation-settings", input, options);
}
