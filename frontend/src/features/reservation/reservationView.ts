// 예약 탭 시간표 규칙 (#433, FR-RSV-002, POL-RSV-005 · 009 · 015). 화면 그리기와 떼어 테스트한다. 날짜는 한국 날짜 'YYYY-MM-DD'.
import type { ReservationLine, ReservationStatus } from "@/lib/api/reservation";
import { addDays } from "@/lib/utils/date";

/** 정책 POL-RSV-009 상태 이름 */
export const STATUS_LABEL: Record<ReservationStatus, string> = {
  BOOKED: "예약됨",
  VISITED: "방문함",
  CANCELED: "취소",
  CANCELED_SAME_DAY: "당일 취소",
  NO_SHOW: "노쇼",
};

/** 정책 POL-RSV-010 '확인 필요' */
export const NEEDS_CHECK_LABEL = "확인 필요";

export type ServiceFilter = "ALL" | "VACCINE" | "GROOMING";

/** 그 날짜가 든 주의 월요일 ~ 일요일 (이번 주(월~일) 판단과 같게, CLAUDE.md 7번) */
export function weekOf(date: string): { start: string; end: string } {
  const [y, m, d] = date.split("-").map(Number);
  const weekday = new Date(Date.UTC(y, m - 1, d)).getUTCDay(); // 0 = 일요일
  const start = addDays(date, weekday === 0 ? -6 : 1 - weekday);
  return { start, end: addDays(start, 6) };
}

/** 주의 7일 (월 ~ 일) */
export function weekDays(date: string): string[] {
  const { start } = weekOf(date);
  return Array.from({ length: 7 }, (_, i) => addDays(start, i));
}

/** 예약 블록 이름: '체리 · 종합백신, 심장사상충' / '콩이 · 미용' (POL-RSV-015) */
export function blockLabel(r: ReservationLine): string {
  const service = r.serviceType === "VACCINE" ? r.vaccineTypes.map((v) => v.name).join(", ") : "미용";
  return `${r.petName} · ${service}`;
}

/** 날짜별 · 시작 시각 순 (서버도 이 순서로 준다) */
export function byDay(lines: ReservationLine[]): Map<string, ReservationLine[]> {
  const map = new Map<string, ReservationLine[]>();
  for (const r of [...lines].sort((a, b) => (a.reservedOn + a.startTime).localeCompare(b.reservedOn + b.startTime))) {
    map.set(r.reservedOn, [...(map.get(r.reservedOn) ?? []), r]);
  }
  return map;
}

/** 'M/D (요일)' */
export function dayLabel(date: string): string {
  const [y, m, d] = date.split("-").map(Number);
  const weekday = "일월화수목금토"[new Date(Date.UTC(y, m - 1, d)).getUTCDay()];
  return `${m}/${d} (${weekday})`;
}
