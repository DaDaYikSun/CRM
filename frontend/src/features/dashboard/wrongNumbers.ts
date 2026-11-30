// S-02 ④ 번호 오류 보호자 모음 (FR-DASH-004, 화면 설계 SCR-S02-02 · 04 · 07, #170). 목록은 서버가 고른 그대로 쓴다 (K17).
export const WRONG_NUMBER_COPY = {
  title: "번호 오류 보호자 모음", // SCR-S02-02 ④
  guide: "다음 방문 때 아이 상세에 번호 확인 배너가 뜹니다", // 정책 4-4 S-02 '번호 오류 모음'
  empty: "아직 기록이 없습니다.", // POL-ERR-008 공통 빈 상태 (정책 4-5 표에 없는 빈 상태)
  columns: { guardian: "보호자", phone: "번호(뒤 4자리)", checkedAt: "마지막 확인" }, // SCR-S02-02 ④ 표 열
} as const;

/** 번호 오류 줄 → S-06 그 보호자 (SCR-S02-07, 화면 설계 8-1 8번 결정) */
export function wrongNumberHref(guardianId: number): string {
  return `/guardians/${guardianId}`;
}

/** 마지막 쪽 번호. 0건이어도 1 */
export function lastWrongNumberPage(total: number, size: number): number {
  return Math.max(1, Math.ceil(total / size));
}
