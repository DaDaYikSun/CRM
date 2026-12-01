// S-06 연락 기록 표 (#158, FR-CNT-001). 화면 문구 · 페이지 계산만 둔다. 판단은 주인(contact)이 저장한 값을 그대로 보여 준다 (K17).
import { RESULT_LABEL } from "@/features/contact/contactRules";
import type { ContactHistoryItem, ContactMethod, TalkedWith } from "@/lib/api/contact";
import type { PageData } from "@/types/common";

/** 정책 4-2 빈 목록: 표에 S-06 연락 기록 행이 없어 POL-ERR-008 공통 문구 */
export const CONTACT_HISTORY_EMPTY = "아직 기록이 없습니다.";

export const CONTACT_HISTORY_TITLE = "연락 기록";

export function lastPage(total: number, size: number): number {
  return Math.max(1, Math.ceil(total / size));
}

/** 서버가 범위 밖 page에 빈 items와 total을 주면, 화면은 마지막 쪽으로 옮긴다. 옮길 곳이 없으면 null (K16 ⑥) */
export function pageToShowInstead(data: PageData<unknown>): number | null {
  if (data.items.length > 0 || data.total === 0) return null;
  const last = lastPage(data.total, data.size);
  return last < data.page ? last : null;
}

/** 화면 설계 SCR-S06-02 연락 기록 표 열 (글자 그대로) */
export const CONTACT_HISTORY_COLUMNS = ["날짜", "아이 · 항목", "방법", "통화한 사람", "결과", "메모", "기록 직원"] as const;

const EMPTY_CELL = "-";
const METHOD_LABEL: Record<ContactMethod, string> = { PHONE: "전화", SMS: "문자" };
const TALKED_WITH_LABEL: Record<TalkedWith, string> = { SELF: "본인", FAMILY: "가족" };

/** 한 줄의 칸 값. 빈 값은 '-'. 결과 없이 모의 발송만 한 줄은 서버 요약(summary)과 같게 '모의 발송' */
export function contactHistoryCells(c: ContactHistoryItem): string[] {
  const result = c.result ? RESULT_LABEL[c.result] : c.mockSms ? "모의 발송" : EMPTY_CELL;
  return [
    c.date,
    `${c.petName} · ${c.itemName}`,
    METHOD_LABEL[c.method],
    c.talkedWith ? TALKED_WITH_LABEL[c.talkedWith] : EMPTY_CELL,
    result,
    c.memo || EMPTY_CELL,
    c.staffName,
  ];
}
