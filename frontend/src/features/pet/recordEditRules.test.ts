import { describe, expect, it } from "vitest";
import type { TimelineLine } from "@/lib/api/pet";
import {
  buildEditInput,
  canSaveEdit,
  changedAtText,
  contactFields,
  editTargetType,
  historyChanges,
  initialForm,
  isEditDirty,
  RECORD_EDIT_COPY,
} from "./recordEditRules";

const TODAY = "2026-11-25";
const base = {
  date: TODAY,
  summary: "미용",
  memo: "전체" as string | null,
  staffName: "미용사",
  recordedAt: "2026-11-25T10:12:00+09:00",
  edited: false,
  editable: true,
};
const grooming: TimelineLine = { ...base, kind: "GROOMING", id: 17, broughtByPhone: "01000000001" };
const noAnswer: TimelineLine = {
  ...base,
  kind: "CONTACT",
  id: 88,
  summary: "종합백신 · 전화 · 본인 · 전화 안 받음",
  memo: "부재",
  method: "PHONE",
  talkedWith: "SELF",
  result: "NO_ANSWER",
  nextContactDate: "2026-11-26",
};
const sms: TimelineLine = { ...base, kind: "CONTACT", id: 91, memo: null, method: "SMS", mockSms: true };

describe("문구 (정책 4-2 · 4-4)", () => {
  it("그대로 쓴다", () => {
    expect(RECORD_EDIT_COPY.edited).toBe("수정됨");
    expect(RECORD_EDIT_COPY.saved).toBe("기록을 고쳤습니다. 이전 값은 수정 이력에 남았습니다.");
    expect(RECORD_EDIT_COPY.guide).toBe(
      "본인이 남긴 기록만, 남긴 날에만 고칠 수 있습니다. 고치면 이전 값이 이력으로 남습니다.",
    );
  });
});

describe("editTargetType", () => {
  it("연락 줄은 CONTACT_LOG, 방문 줄은 VISIT", () => {
    expect(editTargetType("CONTACT")).toBe("CONTACT_LOG");
    expect(editTargetType("VACCINE")).toBe("VISIT");
    expect(editTargetType("GROOMING")).toBe("VISIT");
  });
});

describe("buildEditInput (보낸 칸만 고침)", () => {
  it("바뀐 칸만 보낸다", () => {
    const form = { ...initialForm(grooming, false), memo: "부분 미용" };
    expect(buildEditInput(grooming, form, false)).toEqual({ memo: "부분 미용" });
    expect(isEditDirty(grooming, initialForm(grooming, false), false)).toBe(false);
  });

  it("데려온 사람 번호는 숫자만, 비우면 null", () => {
    expect(buildEditInput(grooming, { ...initialForm(grooming, false), broughtBy: "010-1234-0000" }, false)).toEqual({
      broughtByPhone: "01012340000",
    });
    expect(buildEditInput(grooming, { ...initialForm(grooming, false), broughtBy: "" }, false)).toEqual({
      broughtByPhone: null,
    });
  });

  it("미용사는 번호 처음 값을 받지 않고, 빈칸이면 번호를 그대로 둔다 (POL-ACC-011)", () => {
    const form = initialForm({ ...grooming, broughtByPhone: "0001" }, true);
    expect(form.broughtBy).toBe("");
    expect(buildEditInput(grooming, form, true)).toEqual({});
    expect(buildEditInput(grooming, { ...form, broughtBy: "01099990000" }, true)).toEqual({
      broughtByPhone: "01099990000",
    });
  });

  it("연락: 통화한 사람 · 다음 연락 예정일 · 메모", () => {
    const form = { ...initialForm(noAnswer, false), talkedWith: "FAMILY" as const, nextContactDate: "2026-11-27" };
    expect(buildEditInput(noAnswer, form, false)).toEqual({ talkedWith: "FAMILY", nextContactDate: "2026-11-27" });
    expect(buildEditInput(noAnswer, { ...initialForm(noAnswer, false), memo: " " }, false)).toEqual({ memo: null });
  });

  it("문자 기록은 통화한 사람 · 다음 연락 예정일을 보내지 않는다", () => {
    expect(contactFields(sms)).toEqual({ talkedWith: false, nextContactDate: false });
    const form = { ...initialForm(sms, false), talkedWith: "SELF" as const, nextContactDate: "2026-11-27" };
    expect(buildEditInput(sms, form, false)).toEqual({});
  });
});

describe("canSaveEdit", () => {
  it("메모 200자, 번호 모양", () => {
    expect(canSaveEdit(grooming, { ...initialForm(grooming, false), memo: "가".repeat(201) }, TODAY)).toBe(false);
    // 이모지 150개 메모(UTF-16 300)도 다른 칸을 고쳐 저장할 수 있다 (#653)
    expect(canSaveEdit(grooming, { ...initialForm(grooming, false), memo: "😀".repeat(200) }, TODAY)).toBe(true);
    expect(canSaveEdit(grooming, { ...initialForm(grooming, false), memo: "😀".repeat(201) }, TODAY)).toBe(false);
    expect(canSaveEdit(grooming, { ...initialForm(grooming, false), broughtBy: "010-12" }, TODAY)).toBe(false);
    expect(canSaveEdit(grooming, { ...initialForm(grooming, false), broughtBy: "02-000-0000" }, TODAY)).toBe(true);
  });

  it("전화 안 받음의 다음 연락 예정일은 비우지 않고 오늘부터", () => {
    expect(canSaveEdit(noAnswer, { ...initialForm(noAnswer, false), nextContactDate: "" }, TODAY)).toBe(false);
    expect(canSaveEdit(noAnswer, { ...initialForm(noAnswer, false), nextContactDate: "2026-11-24" }, TODAY)).toBe(false);
    expect(canSaveEdit(noAnswer, { ...initialForm(noAnswer, false), nextContactDate: TODAY }, TODAY)).toBe(true);
  });
});

describe("historyChanges", () => {
  it("칸마다 '이름: 전 → 후', 빈 값은 없음, 통화한 사람은 글자로", () => {
    expect(
      historyChanges({
        before: { memo: "기침", talkedWith: "SELF", broughtByPhone: null },
        after: { memo: "기침, 다음 접종 때 확인", talkedWith: "FAMILY", broughtByPhone: "01000000001" },
        staffName: "데스크 직원",
        changedAt: "2026-11-24T11:02:00+09:00",
      }),
    ).toEqual([
      "메모: 기침 → 기침, 다음 접종 때 확인",
      "통화한 사람: 본인 → 가족",
      "데려온 사람 번호: 없음 → 01000000001",
    ]);
  });

  it("바꾼 시각은 한국 시간 그대로", () => {
    expect(changedAtText("2026-11-24T11:02:00+09:00")).toBe("2026-11-24 11:02");
  });
});
