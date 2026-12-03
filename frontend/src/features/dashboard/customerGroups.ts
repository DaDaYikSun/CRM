// S-02 고객 그룹 · 누락 위험 아이 (FR-DASH-006, 정책 2-9 [제안] 승인, #332). 기준은 서버가 센 숫자를 그대로 보인다 (K17).
// 그룹 이름 · 기준 설명은 정책 2-9의 말 그대로이고, 정책 4-4에 이 영역의 안내 문구는 아직 없다.
import type { CustomerGroups } from "@/lib/api/dashboard";

export const CUSTOMER_GROUP_COPY = {
  title: "고객 그룹",
  guide: "보호자 기준입니다. 무지개다리 아이는 세지 않습니다.",
  riskTitle: "누락 위험 아이",
  riskGuide: "누락 이력이 있고 지금 열린 주기의 예정일이 지났지만 아직 누락 판정 전인 아이입니다.",
  empty: "아직 기록이 없습니다.", // 정책 4-2 · POL-ERR-008 공통 빈 상태
} as const;

export interface GroupFigure {
  key: "loyal" | "regular" | "dormant";
  label: string;
  hint: string;
  count: number;
}

/** 정책 2-9 단골 · 일반 · 휴면 순서와 기준 */
export function groupFigures(g: CustomerGroups["groups"]): GroupFigure[] {
  return [
    { key: "loyal", label: "단골", hint: "마지막 방문 6개월 안 · 최근 12개월 3번 이상", count: g.loyal },
    { key: "regular", label: "일반", hint: "최근 12개월 1번 이상", count: g.regular },
    { key: "dormant", label: "휴면", hint: "마지막 방문 12개월 넘음 · 방문 없음", count: g.dormant },
  ];
}

/** 목록이 전체보다 짧으면 '앞의 n마리만' 보인다는 안내 */
export function riskMoreNote(total: number, shown: number): string | null {
  return total > shown ? `${total}마리 중 오래 지난 ${shown}마리만 보입니다.` : null;
}
