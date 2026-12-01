// S-02 대시보드 기간 선택 (FR-DASH-005, #176). 날짜는 한국 날짜 'YYYY-MM-DD' 글자 그대로 다룬다.
// - 이번 달: 이번 달 1일 ~ 말일
// - 지난 3개월: 이번 달을 넣어 3개월. 두 달 전 1일 ~ 이번 달 말일 (#176 결정: 이번 달 포함)
//   끝을 말일로 보내는 것은 예정일이 오늘 뒤라도 일찍 방문해 완료된 주기를 세려고다 (PR #255 정책 담당 결정)
// - 직접 선택: 오늘까지만 고른다 (화면만 막는다. 서버는 자르지 않는다). 추이가 그릴 수 있는 54주를 넘는 기간도 시작일 칸에서 막는다
//   ('1년 전 오늘 ~ 오늘'이 월요일 기준 54주가 될 수 있어 54주, 정책 7-3 #328 4번. 서버 DashboardTrendService와 같은 값)

export type PeriodKind = "month" | "quarter" | "custom";

export const PERIOD_OPTIONS: { value: PeriodKind; label: string }[] = [
  { value: "month", label: "이번 달" },
  { value: "quarter", label: "지난 3개월" },
  { value: "custom", label: "직접 선택" },
];

/** 정책 4-4 S-02 '기간 선택' */
export const PERIOD_GUIDE = "페이지를 옮기지 않고 다시 계산합니다";

/** 정책 4-2 '입력 값 오류' 공통 문구 (API 설계 7장 18번, #285) */
export const PERIOD_INVALID = "입력한 값을 확인해 주세요.";

/** 추이 주 수 상한. 정책 숫자가 아닌 설계 상한 (정책 7-3 #328 4번, API 설계 3-8) */
export const MAX_TREND_WEEKS = 54;

export interface Period {
  from: string;
  to: string;
}

/** today('YYYY-MM-DD')가 있는 달에서 monthsBack달 전의 1일 */
function firstOfMonth(today: string, monthsBack: number): string {
  const [y, m] = today.split("-").map(Number);
  const index = y * 12 + (m - 1) - monthsBack;
  const year = Math.floor(index / 12);
  const month = (index % 12) + 1;
  return `${year}-${String(month).padStart(2, "0")}-01`;
}

/** today가 있는 달의 말일 */
function lastOfMonth(today: string): string {
  const [y, m] = today.split("-").map(Number);
  const last = new Date(Date.UTC(y, m, 0)).getUTCDate(); // 다음 달 0일 = 이번 달 말일
  return `${today.slice(0, 8)}${String(last).padStart(2, "0")}`;
}

/** 이번 달 · 지난 3개월의 기간 */
export function presetPeriod(kind: Exclude<PeriodKind, "custom">, today: string): Period {
  return { from: firstOfMonth(today, kind === "month" ? 0 : 2), to: lastOfMonth(today) };
}

export interface PeriodError {
  field: "from" | "to"; // 원인이 된 칸에 붙인다 (PR #255 리뷰)
  message: string;
}

/** from이 든 주(월요일)부터 to가 든 주까지 몇 주인지 (서버 DashboardTrendService와 같은 셈) */
export function weekSpan(from: string, to: string): number {
  const monday = (date: string) => {
    const [y, m, d] = date.split("-").map(Number);
    const ms = Date.UTC(y, m - 1, d);
    return ms - ((new Date(ms).getUTCDay() + 6) % 7) * 86_400_000; // 월요일 0 · 일요일 6
  };
  return Math.round((monday(to) - monday(from)) / (7 * 86_400_000)) + 1;
}

/** 직접 선택 입력이 틀렸으면 그 칸과 문구, 맞으면 null. 비었거나 · 시작 > 끝 · 오늘 뒤 · 54주 넘음이면 틀림 */
export function customPeriodError(period: Period, today: string): PeriodError | null {
  const { from, to } = period;
  // 'YYYY-MM-DD'는 글자 비교가 날짜 비교와 같다
  if (!from || from > today) return { field: "from", message: PERIOD_INVALID };
  if (!to || to > today) return { field: "to", message: PERIOD_INVALID };
  if (from > to) return { field: "from", message: PERIOD_INVALID };
  if (weekSpan(from, to) > MAX_TREND_WEEKS) return { field: "from", message: PERIOD_INVALID };
  return null;
}

/** 다음 한국 자정까지 남은 ms (한국은 서머타임이 없어 UTC+9 고정) */
export function msUntilKstMidnight(nowMs: number): number {
  const day = 86_400_000;
  return day - ((nowMs + 9 * 3_600_000) % day);
}
