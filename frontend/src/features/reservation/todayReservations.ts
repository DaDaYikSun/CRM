// 오늘 예약 숫자 · 미용 줄 배지 (#437, K26, FR-RSV-002). 예약표(GET /api/reservations)의 오늘 줄을 그대로 센다: 화면에서 상태를 다시 판단하지 않는다 (K17).
// '예약'은 취소 · 당일 취소를 뺀 것이다 (노쇼는 예약으로 센다: 대시보드가 '노쇼 n건'을 따로 보인다).
import type { ReservationLine } from "@/lib/api/reservation";

export function isActive(line: ReservationLine): boolean {
  return line.status !== "CANCELED" && line.status !== "CANCELED_SAME_DAY";
}

/** 대시보드 '오늘 예약 n건 · 노쇼 n건' */
export function todaySummary(lines: ReservationLine[]): { booked: number; noShow: number } {
  return { booked: lines.filter(isActive).length, noShow: lines.filter((l) => l.status === "NO_SHOW").length };
}

export const TODAY_RESERVATION_COPY = {
  mine: (n: number) => `오늘 내 예약 ${n}건`,
  mineLink: "예약관리에서 보기",
  badge: (time: string) => `예약 ${time}`,
  cardLabel: "오늘 예약",
  cardValue: (s: { booked: number; noShow: number }) => `${s.booked}건 · 노쇼 ${s.noShow}건`,
  cardLink: "예약관리 열기",
} as const;
