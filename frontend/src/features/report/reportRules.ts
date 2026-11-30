// S-10 일정 요약 리포트의 문구와 표시 규칙 (FR-RPT-001, POL-RPT-001~003, 화면 설계 SCR-S10-02 · 03).
// 문구는 정책 4-4 · POL-ERR-008 · 상태 배지 표 그대로다. 표 머리 · 칸 이름은 화면 설계 SCR-S10-02와 FR-ADM-009 항목 이름.
import type { ReportResponse } from "@/lib/api/report";
import { PET_COPY, scheduleBadge } from "@/features/pet/petRules";

export const REPORT_COPY = {
  /** 정책 4-4 S-10 '제목 위 (인쇄에는 나오지 않음)' */
  guide: "보호자에게 건네는 일정 요약입니다. 진료 내용은 담지 않습니다. [출력]을 누르면 A4 한 장으로 인쇄합니다.",
  /** POL-ERR-008 공통 빈 상태 (정책 4-2 아래 'S-10 항목별 빈 칸') */
  empty: "아직 기록이 없습니다.",
} as const;

type NextSchedule = NonNullable<ReportResponse["sections"]["nextSchedules"]>[number];

/** 다음 예정일 표의 '항목': 접종 종류 이름(없으면 '접종') 또는 '미용' (S-07과 같게) */
export function scheduleItemName(s: Pick<NextSchedule, "serviceType" | "vaccineTypeName">): string {
  return s.serviceType === "VACCINE" ? (s.vaccineTypeName ?? "접종") : "미용";
}

/** 다음 예정일 표의 '상태': 저장된 누락이면 '누락', 예정일이 지났으면 '예정 지남', 아니면 빈칸 (상태 배지 표) */
export function scheduleStatus(s: Pick<NextSchedule, "missed" | "dueDate">, today: string): string {
  const badge = scheduleBadge(s.missed, s.dueDate, today);
  return badge === "missed" ? PET_COPY.missed : badge === "late" ? PET_COPY.late : "";
}
