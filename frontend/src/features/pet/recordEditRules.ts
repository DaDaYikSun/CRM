// S-07 기록 수정 창 · 수정 이력 규칙 (FR-COM-004, POL-DATA-006 · 007, 화면 설계 SCR-COM-15 · SCR-S07-04, #178).
// 문구는 정책 4-2 · 4-4 그대로. 고칠 수 있는 칸은 API 설계 3-5 · 3-6 (방문: 메모 · 데려온 사람 번호, 연락: 메모 · 통화한 사람 · 다음 연락 예정일).
import type { TalkedWith } from "@/lib/api/contact";
import type { TimelineLine } from "@/lib/api/pet";
import type { ContactEditInput, EditHistoryItem, EditTargetType, VisitEditInput } from "@/lib/api/recordEdit";
import { broughtByValue, isBroughtByValid, MEMO_MAX } from "@/features/visit/visitRules";

export const RECORD_EDIT_COPY = {
  edited: "수정됨", // 정책 4-2 기록 수정 표시 · 상태 배지
  guide: "본인이 남긴 기록만, 남긴 날에만 고칠 수 있습니다. 고치면 이전 값이 이력으로 남습니다.", // 정책 4-4 S-07 기록 수정 창
  saved: "기록을 고쳤습니다. 이전 값은 수정 이력에 남았습니다.", // 정책 4-2 기록 수정 저장
  // [?] 창 제목 문구는 정책 4장에 없다. 화면 설계 SCR-S07-02의 모달 이름('기록 수정', '수정 이력')을 그대로 쓴다
  editTitle: "기록 수정",
  historyTitle: "수정 이력",
  historyEmpty: "아직 기록이 없습니다.", // 정책 4-2 빈 상태 공통 문구 (POL-ERR-008)
  valueCheck: "입력한 값을 확인해 주세요.", // 정책 4-2 입력 값 오류
} as const;

/** 이력 · 수정 창의 칸 이름 (화면 설계 SCR-S09-02 · S-04 연락 패널 칸 이름과 같다). 모르는 칸은 그대로 보인다 */
export const FIELD_LABEL: Record<string, string> = {
  memo: "메모",
  broughtByPhone: "데려온 사람 번호",
  talkedWith: "통화한 사람",
  nextContactDate: "다음 연락 예정일",
};

const TALKED_WITH_LABEL: Record<TalkedWith, string> = { SELF: "본인", FAMILY: "가족" };

/** 수정 이력 칸이 무엇을 가리키는지 (C20 targetType) */
export function editTargetType(kind: TimelineLine["kind"]): EditTargetType {
  return kind === "CONTACT" ? "CONTACT_LOG" : "VISIT";
}

/** 수정 창 입력 값 (빈칸은 ""). 처음 값은 타임라인 줄에서 온다 */
export interface EditForm {
  memo: string;
  broughtBy: string;
  talkedWith: TalkedWith | "";
  nextContactDate: string;
}

export function initialForm(line: TimelineLine, groomer: boolean): EditForm {
  return {
    memo: line.memo ?? "",
    // 미용사에게는 뒤 4자리만 오므로 처음 값을 채우지 않는다 (POL-ACC-011). 적으면 새 번호로 바꾼다
    broughtBy: groomer ? "" : (line.broughtByPhone ?? ""),
    talkedWith: line.talkedWith ?? "",
    nextContactDate: line.nextContactDate ?? "",
  };
}

/** 이 연락 줄에서 고칠 수 있는 칸: 통화한 사람은 전화 기록, 다음 연락 예정일은 '전화 안 받음' 기록만 (서버 ContactEditRule과 같다) */
export function contactFields(line: TimelineLine): { talkedWith: boolean; nextContactDate: boolean } {
  return { talkedWith: line.method === "PHONE", nextContactDate: line.result === "NO_ANSWER" };
}

/** 저장할 수 있는지: 메모 200자, 번호 모양, 다음 연락 예정일은 비우지 않고 오늘부터 */
export function canSaveEdit(line: TimelineLine, form: EditForm, today: string): boolean {
  if (form.memo.length > MEMO_MAX) return false;
  if (line.kind === "CONTACT") {
    if (!contactFields(line).nextContactDate) return true;
    return form.nextContactDate !== "" && form.nextContactDate >= today;
  }
  return isBroughtByValid(form.broughtBy);
}

/**
 * 보낼 값: 처음 값과 달라진 칸만 (API '보낸 칸만 고침'). 바뀐 것이 없으면 빈 객체.
 * 미용사의 데려온 사람 번호는 빈칸이면 그대로 둔다 (처음 값을 받지 않았으므로 지운 것으로 보지 않는다)
 */
export function buildEditInput(
  line: TimelineLine,
  form: EditForm,
  groomer: boolean,
): VisitEditInput | ContactEditInput {
  const start = initialForm(line, groomer);
  const memo = form.memo.trim() || null;
  const changed: Record<string, string | null> = {};
  if (memo !== (start.memo.trim() || null)) changed.memo = memo;
  if (line.kind === "CONTACT") {
    const fields = contactFields(line);
    if (fields.talkedWith && form.talkedWith !== start.talkedWith) changed.talkedWith = form.talkedWith || null;
    if (fields.nextContactDate && form.nextContactDate !== start.nextContactDate) {
      changed.nextContactDate = form.nextContactDate;
    }
    return changed as ContactEditInput;
  }
  const phone = broughtByValue(form.broughtBy);
  const startPhone = broughtByValue(start.broughtBy);
  if (phone !== startPhone && !(groomer && phone === null)) changed.broughtByPhone = phone;
  return changed as VisitEditInput;
}

/** 입력이 처음 값과 달라 닫으면 사라지는지 (나가기 경고, FR-COM-003) */
export function isEditDirty(line: TimelineLine, form: EditForm, groomer: boolean): boolean {
  return Object.keys(buildEditInput(line, form, groomer)).length > 0;
}

function show(field: string, value: string | null | undefined): string {
  if (value === null || value === undefined || value === "") return "없음";
  if (field === "talkedWith") return TALKED_WITH_LABEL[value as TalkedWith] ?? value;
  return value;
}

/** 수정 한 번을 칸마다 "이름: 전 → 후"로 (B-06 변경 이력과 같은 모양) */
export function historyChanges(item: EditHistoryItem): string[] {
  return Object.keys(item.after).map(
    (field) =>
      `${FIELD_LABEL[field] ?? field}: ${show(field, item.before?.[field])} → ${show(field, item.after[field])}`,
  );
}

/** 'YYYY-MM-DDTHH:mm:ss+09:00' → 'YYYY-MM-DD HH:mm' (서버가 한국 시간으로 준다) */
export function changedAtText(changedAt: string): string {
  return `${changedAt.slice(0, 10)} ${changedAt.slice(11, 16)}`;
}
