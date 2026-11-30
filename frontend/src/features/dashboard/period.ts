// S-02 대시보드 기간 선택 (FR-DASH-005, #176). 날짜는 한국 날짜 'YYYY-MM-DD' 글자 그대로 다룬다.
// - 이번 달: 이번 달 1일 ~ 말일
// - 지난 3개월: 이번 달을 넣어 3개월. 두 달 전 1일 ~ 이번 달 말일 (#176 결정: 이번 달 포함)
//   끝을 말일로 보내는 것은 예정일이 오늘 뒤라도 일찍 방문해 완료된 주기를 세려고다 (PR #255 정책 담당 결정)
// - 직접 선택: 오늘까지만 고른다 (화면만 막는다. 서버는 자르지 않는다)

export type PeriodKind = "month" | "quarter" | "custom";

export const PERIOD_OPTIONS: { value: PeriodKind; label: string }[] = [
  { value: "month", label: "이번 달" },
  { value: "quarter", label: "지난 3개월" },
  { value: "custom", label: "직접 선택" },
];

/** 정책 4-4 S-02 '기간 선택' */
export const PERIOD_GUIDE = "페이지를 옮기지 않고 다시 계산합니다";

/** 칸 이름으로 만들 수 없는 입력 오류의 공통 문구 (API 설계 7장 18번, 정해지기 전 임시) */
export const PERIOD_INVALID = "입력한 값을 확인해 주세요.";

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

/** 직접 선택 입력이 틀렸으면 그 칸과 문구, 맞으면 null. 비었거나 · 시작 > 끝 · 오늘 뒤면 틀림 */
export function customPeriodError(period: Period, today: string): PeriodError | null {
  const { from, to } = period;
  // 'YYYY-MM-DD'는 글자 비교가 날짜 비교와 같다
  if (!from || from > today) return { field: "from", message: PERIOD_INVALID };
  if (!to || to > today) return { field: "to", message: PERIOD_INVALID };
  if (from > to) return { field: "from", message: PERIOD_INVALID };
  return null;
}

/** 다음 한국 자정까지 남은 ms (한국은 서머타임이 없어 UTC+9 고정) */
export function msUntilKstMidnight(nowMs: number): number {
  const day = 86_400_000;
  return day - ((nowMs + 9 * 3_600_000) % day);
}
