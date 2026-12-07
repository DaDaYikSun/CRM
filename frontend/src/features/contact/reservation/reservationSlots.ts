// 예약 날짜 · 시간 고르기 규칙 (#434, 정책 2-10). 날짜 · 시간은 한국 시간 'YYYY-MM-DD' · 'HH:mm' 문자열로 다룬다.
// 고정값은 정책 그대로 코드에 두고(30분 칸 POL-RSV-005, 2개월 POL-RSV-021), 설정값은 ReservationSettings로 받는다.
// 서버(#431)도 같은 검사를 한다. 이 함수들은 고를 수 없는 칸을 미리 막는 안내용이다.
import type { ReservationSettings } from "@/lib/api/reservation";

/** 시간표 한 칸 (POL-RSV-005, 고정값) */
export const SLOT_MINUTES = 30;
/** 미래 예약은 오늘부터 이만큼 뒤까지 (POL-RSV-021, 고정값) */
export const BOOKING_MONTHS = 2;

/** 지금 한국 시간 'HH:mm' (오늘 지난 칸 막기, CLAUDE.md 7번) */
export function nowKstHhmm(now: Date = new Date()): string {
  return new Intl.DateTimeFormat("en-GB", { timeZone: "Asia/Seoul", hour: "2-digit", minute: "2-digit", hour12: false }).format(now);
}

/** 'HH:mm' → 하루 시작부터 분 */
export function toMinutes(hhmm: string): number {
  const [h, m] = hhmm.split(":").map(Number);
  return h * 60 + m;
}

/** 분 → 'HH:mm' */
export function toHhmm(minutes: number): string {
  return `${String(Math.floor(minutes / 60)).padStart(2, "0")}:${String(minutes % 60).padStart(2, "0")}`;
}

/** 'YYYY-MM-DD'의 요일 한 글자 ('일' ~ '토') */
export function weekdayOf(date: string): string {
  return "일월화수목금토"[new Date(`${date}T00:00:00Z`).getUTCDay()];
}

/** 영업시간 안의 30분 칸 시작 시각. 걸리는 시간이 닫는 시각을 넘는 칸은 뺀다 (POL-RSV-004 · 005 · 006) */
export function slotStarts(settings: ReservationSettings, durationMinutes: number): string[] {
  const starts: string[] = [];
  const close = toMinutes(settings.closeTime);
  for (let t = toMinutes(settings.openTime); t + durationMinutes <= close; t += SLOT_MINUTES) {
    starts.push(toHhmm(t));
  }
  return starts;
}

/** 'YYYY-MM-DD'에서 몇 달 뒤. 그달에 없는 날이면 그달 마지막 날 (서버 LocalDate.plusMonths와 같게) */
export function plusMonths(date: string, months: number): string {
  const [y, m, d] = date.split("-").map(Number);
  const total = y * 12 + (m - 1) + months;
  const year = Math.floor(total / 12);
  const month = total - year * 12 + 1;
  const last = new Date(Date.UTC(year, month, 0)).getUTCDate();
  return `${year}-${String(month).padStart(2, "0")}-${String(Math.min(d, last)).padStart(2, "0")}`;
}

/** 요일 (0 = 일요일). 날짜만 보므로 시간대와 상관없다 */
function weekday(date: string): number {
  const [y, m, d] = date.split("-").map(Number);
  return new Date(Date.UTC(y, m - 1, d)).getUTCDay();
}

/** 예약할 수 있는 날: 오늘 ~ 2개월 뒤, 쉬는 요일이 아님 (POL-RSV-004 · 021) */
export function isBookableDate(date: string, today: string, settings: ReservationSettings): boolean {
  return date >= today && date <= plusMonths(today, BOOKING_MONTHS) && !settings.closedWeekdays.includes(weekday(date));
}

/** 오늘이면 지금보다 늦게 시작하는 칸만 (지난 시간은 예약 불가, POL-RSV-021). nowHhmm은 한국 시간 'HH:mm' */
export function availableStarts(
  date: string,
  today: string,
  nowHhmm: string,
  settings: ReservationSettings,
  durationMinutes: number,
): string[] {
  if (!isBookableDate(date, today, settings)) return [];
  const starts = slotStarts(settings, durationMinutes);
  return date === today ? starts.filter((s) => s > nowHhmm) : starts;
}
