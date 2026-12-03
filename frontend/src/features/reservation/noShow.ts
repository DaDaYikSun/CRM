// 노쇼 '확인 필요' 판단 (#436, POL-RSV-010). 예약 탭 시간표(#433)와 대시보드가 같이 쓴다.
// 날짜 · 시각은 한국 시간 'YYYY-MM-DD' · 'HH:mm' 문자열. 노쇼는 데스크가 직접 표시하고 이 함수는 표시만 돕는다.

export type ReservationStatus = "BOOKED" | "VISITED" | "CANCELED" | "CANCELED_SAME_DAY" | "NO_SHOW";

/** 시작 시각 + 이만큼 지나도 방문 기록이 없으면 '확인 필요' (POL-RSV-010, 고정값) */
export const NO_SHOW_CHECK_MINUTES = 30;

function addMinutes(hhmm: string, minutes: number): number {
  const [h, m] = hhmm.split(":").map(Number);
  return h * 60 + m + minutes;
}

/**
 * '예약됨' 예약이 시작 시각 + 30분이 지났으면 true. 취소 · 당일 취소 · 노쇼 · 방문함은 보이지 않는다 (POL-RSV-010).
 * 지난 날짜는 시각과 상관없이 지났다. 방문을 기록하면 상태가 '방문함'으로 바뀌므로 방문 여부는 상태로 본다 (POL-RSV-012).
 */
export function needsNoShowCheck(
  r: { status: ReservationStatus; reservedOn: string; startTime: string },
  today: string,
  nowHhmm: string,
): boolean {
  if (r.status !== "BOOKED") return false;
  // 날짜까지 합쳐 분으로 센다: 어제 23:50 예약은 오늘 00:20부터 '확인 필요' (자정 넘김, PR #461 CodeRabbit 리뷰)
  const days = (Date.parse(`${today}T00:00:00Z`) - Date.parse(`${r.reservedOn}T00:00:00Z`)) / 86_400_000;
  const [h, m] = nowHhmm.split(":").map(Number);
  return days * 1440 + h * 60 + m >= addMinutes(r.startTime, NO_SHOW_CHECK_MINUTES);
}
