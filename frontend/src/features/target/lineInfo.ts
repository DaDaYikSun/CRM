// S-03 연락 대상 줄에 보일 정보 (FR-TGT-004, POL-TGT-010, 화면 설계 SCR-S03-02, #173). 화면 그리기와 떼어 테스트한다.
// 글자는 이미 화면에 쓰는 이름을 그대로 쓴다: 주의 태그(guardianRules TAG_LABELS), 결과 유형(contactRules RESULT_LABEL),
// 연락 방법(연락 패널과 같은 '전화' · '문자').
import type { TargetLine } from "@/lib/api/target";
import { TAG_LABELS } from "@/features/customer/guardian/guardianRules";
import type { GuardianTagCode } from "@/lib/api/customer";
import { RESULT_LABEL } from "@/features/contact/contactRules";
import type { PageData } from "@/types/common";

export const METHOD_LABEL = { PHONE: "전화", SMS: "문자" } as const;

/** 주의 태그 한 개의 글자. '연락 선호 시간'은 메모를 붙인다 (연락 패널과 같음) */
export function tagText(tag: string, contactTimeNote: string | null): string {
  const label = TAG_LABELS[tag as GuardianTagCode] ?? tag;
  return tag === "CONTACT_TIME" && contactTimeNote ? `${label}: ${contactTimeNote}` : label;
}

/** '처리됨' 줄 뒤에 붙일 '결과 · 직원 시간' (SCR-S03-02 '처리됨 · 결과 · 직원'). 없는 값은 뺀다 */
export function processedDetail(p: NonNullable<TargetLine["processedToday"]>): string {
  const who = [p.staffName, p.time].filter(Boolean).join(" ");
  return [p.result ? RESULT_LABEL[p.result] : null, who || null].filter(Boolean).join(" · ");
}

/** 목록 아래 '1–20 / N가구 · 20개씩' (SCR-S03-02). 마지막보다 큰 쪽은 받은 줄이 없어 범위만 빼고 전체 수는 남긴다 (K16 ⑥, #326) */
export function pagerSummary(data: PageData<unknown>): string {
  const total = `${data.total}가구 · ${data.size}개씩`;
  if (data.items.length === 0) return total;
  const from = (data.page - 1) * data.size + 1;
  return `${from}–${from + data.items.length - 1} / ${total}`;
}

/** [이전]이 갈 쪽. 조회가 실패해 data가 없어도 요청한 쪽이 2 이상이면 남기고, 마지막보다 큰 쪽이면 마지막 쪽으로 (#326) */
export function prevPage(page: number, data: PageData<unknown> | null): number | null {
  if (page <= 1) return null;
  return data ? Math.max(1, Math.min(page - 1, Math.ceil(data.total / data.size))) : page - 1;
}

/** 정책 4-4 'S-03 누락 탭' 기준 안내 (#415). 일수는 설정값(누락 기준, POL-MISS-001)을 넣는다. 판정 시각은 K20 */
export function missedGuide(missThresholdDays: number): string {
  return `예정일에서 누락 기준(${missThresholdDays}일)이 지나도록 그 서비스로 오지 않은 아이입니다. 매일 0시에 판정합니다.`;
}
