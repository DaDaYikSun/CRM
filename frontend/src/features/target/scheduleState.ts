// 예정 항목 상태 배지 (정책 4장 '상태 배지', 컴포넌트 설계 CMP-U20 ScheduleChip). 글자는 정책 그대로.
import type { TargetItem } from "@/lib/api/target";

export type ScheduleState = "normal" | "today" | "late" | "missed";

/** 누락은 저장된 판정(missed)만 본다. 날짜로 다시 계산하지 않는다 (T13). today는 한국 시간 'YYYY-MM-DD' */
export function scheduleState(item: TargetItem, today: string): ScheduleState {
  if (item.missed) return "missed";
  if (item.dueDate === today) return "today";
  if (item.dueDate < today) return "late";
  return "normal";
}

export function stateBadge(item: TargetItem, state: ScheduleState): string | null {
  switch (state) {
    case "missed":
      return "누락";
    case "late":
      return "예정 지남";
    case "today":
      return item.serviceType === "VACCINE" ? "오늘 접종" : "오늘 미용";
    default:
      return null;
  }
}

/** 'YYYY-MM-DD' 두 날의 날짜 차 (b - a) */
function daysBetween(a: string, b: string): number {
  const utc = (d: string) => Date.UTC(Number(d.slice(0, 4)), Number(d.slice(5, 7)) - 1, Number(d.slice(8, 10)));
  return Math.round((utc(b) - utc(a)) / 86_400_000);
}

/**
 * 지난 일수 (FR-TGT-005, #440, 정책 4-4 [제안]). 누락은 저장된 판정일부터 '누락 n일째'(판정한 날이 1일째),
 * 아니면 예정일이 지난 만큼 '예정일 n일 지남'. 지나지 않았으면 없다
 */
export function elapsedLabel(item: Pick<TargetItem, "dueDate" | "missed" | "missedAt">, today: string): string | null {
  if (item.missed && item.missedAt) return `누락 ${daysBetween(item.missedAt, today) + 1}일째`;
  const late = daysBetween(item.dueDate, today);
  return late > 0 ? `예정일 ${late}일 지남` : null;
}

/** 예정 항목 이름: 접종이면 접종 종류, 미용이면 '미용' */
export function itemLabel(item: TargetItem): string {
  return item.serviceType === "VACCINE" ? (item.vaccineTypeName ?? "") : "미용";
}
