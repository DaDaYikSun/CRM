// 날짜는 한국 시간 기준 (CLAUDE.md 7번, API 설계 1-4). '이번 주'는 월요일~일요일 (POL-TGT-001).
// 서버가 '오늘'을 판단하는 것이 기준이고, 이 함수들은 화면 표시 · 입력 기본값에 쓴다.

export const KST_TIME_ZONE = "Asia/Seoul";

const ymdFormatter = new Intl.DateTimeFormat("en-CA", {
  timeZone: KST_TIME_ZONE,
  year: "numeric",
  month: "2-digit",
  day: "2-digit",
});

/** 한국 시간 기준 날짜 'YYYY-MM-DD' */
export function toKstDateString(date: Date): string {
  return ymdFormatter.format(date);
}

/** 오늘 (한국 시간) 'YYYY-MM-DD' */
export function todayKst(now: Date = new Date()): string {
  return toKstDateString(now);
}

/** 'YYYY-MM-DD'에 n일을 더한 날 */
export function addDays(ymd: string, days: number): string {
  const [y, m, d] = ymd.split("-").map(Number);
  const utc = new Date(Date.UTC(y, m - 1, d + days));
  return utc.toISOString().slice(0, 10);
}

/** 그 날짜가 든 주의 월요일 ~ 일요일 (이번 주(월~일) 판단과 같게, CLAUDE.md 7번) */
export function weekOf(date: string): { start: string; end: string } {
  const [y, m, d] = date.split("-").map(Number);
  const weekday = new Date(Date.UTC(y, m - 1, d)).getUTCDay(); // 0 = 일요일
  const start = addDays(date, weekday === 0 ? -6 : 1 - weekday);
  return { start, end: addDays(start, 6) };
}
