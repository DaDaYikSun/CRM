// S-11 미용의 문구와 표시 규칙 (FR-VIS-002, 화면 설계 SCR-S11). 문구는 정책 정의서 4-2 · 4-4 · 상태 배지 표 그대로다.
import type { GroomingTab } from "@/lib/api/grooming";

export const GROOMING_COPY = {
  title: "미용",
  listTitle: "미용 예정 목록",
  /** 정책 4-4 S-11 미용 기록 안내 */
  recordNote: "기록하면 다음 미용 예정일을 다시 계산합니다.",
  /** 정책 4-2 상태 배지 */
  badge: { today: "오늘 미용", late: "예정 지남", missed: "누락", done: "미용 완료" },
} as const;

export const TABS: { value: GroomingTab; label: string }[] = [
  { value: "today", label: "오늘" },
  { value: "week", label: "이번 주(월~일)" },
];

/** 개인 미용 주기의 계산 근거 (POL-CYC-002 · 003) */
export function intervalBasisLabel(basis: "DEFAULT" | "MEDIAN"): string {
  return basis === "MEDIAN" ? "최근 미용 간격의 중앙값" : "털 유형 기본 간격";
}
