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

/** '완료됨' 줄 뒤에 붙일 '결과 · 직원 시간' (SCR-S03-02 '완료됨 · 결과 · 직원'). 없는 값은 뺀다 */
export function processedDetail(p: NonNullable<TargetLine["processedToday"]>): string {
  const who = [p.staffName, p.time].filter(Boolean).join(" ");
  return [p.result ? RESULT_LABEL[p.result] : null, who || null].filter(Boolean).join(" · ");
}

/** 목록 아래 '1–10 / N가구 · 10개씩' (SCR-S03-02). 마지막보다 큰 쪽은 받은 줄이 없어 범위만 빼고 전체 수는 남긴다 (K16 ⑥, #326) */
export function pagerSummary(data: PageData<unknown>): string {
  const total = `${data.total}가구 · ${data.size}개씩`;
  if (data.items.length === 0) return total;
  const from = (data.page - 1) * data.size + 1;
  return `${from}–${from + data.items.length - 1} / ${total}`;
}

/** S-03 화면 문구 (정책 4-4). {일수}는 화면이 채운다 */
export const TARGET_COPY = {
  /**
   * 4-4 'S-03 누락 탭 목록 위' (#415). 누락 기준은 주기를 만들 때 복사하므로(POL-MISS-001) 지금 설정값과
   * 예전 주기의 기준이 다를 수 있음을 같이 적는다 (PR #419 리뷰). 판정 시각은 K20
   */
  missedGuide:
    "예정일에서 누락 기준이 지나도록 그 서비스로 오지 않은 아이입니다. 누락 기준은 지금 {일수}일이고, 기준을 바꾸기 전에 잡힌 예정은 그때 기준으로 봅니다. 매일 0시에 판정합니다.",
} as const;

/** 누락 탭 기준 안내에 지금 설정값(B-03 누락 기준)을 넣는다 */
export function missedGuide(missThresholdDays: number): string {
  return TARGET_COPY.missedGuide.replace("{일수}", String(missThresholdDays));
}

/** 목록 편의 문구 (FR-TGT-005, #440, 정책 4-2 · 4-4 [제안]) */
export const TARGET_LIST_COPY = {
  emptyDone: "오늘 완료한 보호자가 없습니다.",
  todayProgress: (h: { total: number; done: number }) => `오늘 ${h.total}집 중 ${h.done}집 완료`,
  openNext: (name: string) => `다음 보호자 열기: ${name}`,
} as const;

/**
 * 연락 결과 저장 뒤 패널을 닫는지 (#680). 결과 저장(안내 문구가 있음)이고, 저장한 보호자의 패널이 아직 열려 있을 때만.
 * 저장 응답을 기다리는 사이 다른 보호자 패널을 열었으면 그 패널과 입력을 지킨다 (FR-COM-003, PR #681 리뷰)
 */
export function closesAfterSave(savedMessage: string | undefined, savedGuardianId: number, openGuardianId: number | null): boolean {
  return savedMessage !== undefined && openGuardianId === savedGuardianId;
}

/** 저장한 보호자 다음 줄부터 아직 처리 안 한 첫 보호자, 끝까지 없으면 앞에서부터. 없으면 null (#440) */
export function nextGuardian(
  lines: Pick<TargetLine, "guardianId" | "guardianName" | "processedToday">[],
  current: number | null,
): { guardianId: number; guardianName: string } | null {
  const at = lines.findIndex((l) => l.guardianId === current);
  const ordered = [...lines.slice(at + 1), ...lines.slice(0, Math.max(at, 0))];
  const found = ordered.find((l) => l.guardianId !== current && l.processedToday === null);
  return found ? { guardianId: found.guardianId, guardianName: found.guardianName } : null;
}
