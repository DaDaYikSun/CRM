// S-10 일정 요약 리포트의 문구와 표시 규칙 (FR-RPT-001, POL-RPT-001~003, 화면 설계 SCR-S10-02 · 03).
// 문구는 정책 4-4 · POL-ERR-008 · 상태 배지 표 그대로다. 표 머리 · 칸 이름은 화면 설계 SCR-S10-02와 FR-ADM-009 항목 이름.
import type { ReportResponse } from "@/lib/api/report";

export const REPORT_COPY = {
  /** 정책 4-4 S-10 '제목 위 (인쇄에는 나오지 않음)' */
  guide: "보호자에게 건네는 일정 요약입니다. 진료 내용은 담지 않습니다. [출력]을 누르면 A4 한 장으로 인쇄합니다.",
  /** POL-ERR-008 공통 빈 상태 (정책 4-2 아래 'S-10 항목별 빈 칸') */
  empty: "아직 기록이 없습니다.",
  /** 정책 4-4 S-10 '다음 예정일 상태 칸' (보호자용, 직원용 배지 글자는 쓰지 않는다, #277) */
  upcoming: "예정",
  past: "지남",
  /** 정책 4-4 S-10 '진료 · 상담 · 홈케어 안내' 칸 제목 (B-05 병원 공통 문구, #413) */
  careTitle: "진료 · 상담 · 홈케어 안내",
  /** 정책 4-4 S-10 워터마크: 병원 이름이 없을 때 (#413) */
  watermarkFallback: "돌아올개 CRM",
} as const;

/** 워터마크 글자: 병원 이름(B-04 설정), 비면 서비스 이름 (#413) */
export function watermarkText(hospitalName: string | null | undefined): string {
  return hospitalName?.trim() || REPORT_COPY.watermarkFallback;
}

/** 정책 4-4 S-10 '다음 예정일 표 아래 (지난 예정일이 있을 때만)'. 전화번호는 하이픈 형식으로 넘긴다 */
export function pastDueNote(hospitalPhone: string): string {
  return `예정일이 지난 항목은 ${hospitalPhone}로 예약해 주세요.`;
}

type NextSchedule = NonNullable<ReportResponse["sections"]["nextSchedules"]>[number];

/** 다음 예정일 표의 '항목': 접종 종류 이름(없으면 '접종') 또는 '미용' (S-07과 같게) */
export function scheduleItemName(s: Pick<NextSchedule, "serviceType" | "vaccineTypeName">): string {
  return s.serviceType === "VACCINE" ? (s.vaccineTypeName ?? "접종") : "미용";
}

/** 지난 예정일인지: 저장된 누락이거나 예정일이 오늘보다 앞 (누락은 다시 계산하지 않고 저장된 값, K12) */
export function isPastDue(s: Pick<NextSchedule, "missed" | "dueDate">, today: string): boolean {
  return s.missed || s.dueDate < today;
}

/** 다음 예정일 표의 '상태': 오늘이거나 뒤면 '예정', 지났으면 '지남'. '예정 지남' · '누락' 모두 '지남' (정책 4-4 S-10, #277) */
export function scheduleStatus(s: Pick<NextSchedule, "missed" | "dueDate">, today: string): string {
  return isPastDue(s, today) ? REPORT_COPY.past : REPORT_COPY.upcoming;
}
