// S-07 번호 확인 배너 (FR-CUS-006, POL-REG-008, 화면 설계 SCR-S07-02 · 03 · 04 · 05). 문구는 정책 4-2 그대로다.
import type { Role } from "@/types/common";

export const PHONE_CHECK_COPY = {
  /** 정책 4-2 '번호 오류 보호자 방문' */
  wrong: "번호 오류로 표시된 보호자입니다. 새 번호를 확인해 주세요.",
  confirm: "확인함",
  edit: "번호 수정",
} as const;

/** 정책 4-2 '번호 확인'. 날짜는 서버가 준 YYYY-MM-DD 그대로 */
export function staleMessage(phoneCheckedAt: string): string {
  return `번호를 확인해 주세요 (마지막 확인: ${phoneCheckedAt})`;
}

export interface PhoneCheckState {
  phoneStatus: "OK" | "WRONG";
  phoneCheckedAt: string;
  phoneCheckNeeded: boolean;
}

/**
 * 배너 문구. 띄우지 않으면 null.
 * - 1년 판단은 서버 phoneCheckNeeded만 쓴다 (화면이 날짜로 다시 계산하지 않는다, API 설계 3-3)
 * - '번호 오류'가 먼저 (#170 완료 조건, 정책 4-2)
 * - 미용사에게는 배너가 없다 (SCR-S07-05, 8-1 7번 결정: 버튼이 부르는 API가 미용사 거부)
 */
export function phoneBannerMessage(guardian: PhoneCheckState, role: Role): string | null {
  if (role === "GROOMER" || !guardian.phoneCheckNeeded) return null;
  return guardian.phoneStatus === "WRONG" ? PHONE_CHECK_COPY.wrong : staleMessage(guardian.phoneCheckedAt);
}

/** [번호 수정] → S-06 그 보호자 (SCR-S07-07, #170 정책 담당 결정: 배너 안에서 고치지 않는다) */
export function guardianHref(guardianId: number): string {
  return `/guardians/${guardianId}`;
}
