import { describe, expect, it } from "vitest";
import { broughtByValue, canSave, isBroughtByValid, isVisitDirty, savedMessage } from "./visitRules";

const TODAY = "2026-11-25";

describe("canSave", () => {
  it("접종은 종류가 있어야 저장된다", () => {
    expect(canSave("VACCINE", "", TODAY, "", TODAY)).toBe(false);
    expect(canSave("VACCINE", "1", TODAY, "", TODAY)).toBe(true);
  });

  it("미용은 종류 없이 저장된다", () => {
    expect(canSave("GROOMING", "", TODAY, "", TODAY)).toBe(true);
    // 메모는 이모지도 한 글자 (서버 codePointCount, #653)
    expect(canSave("GROOMING", "", TODAY, "😀".repeat(200), TODAY)).toBe(true);
    expect(canSave("GROOMING", "", TODAY, "😀".repeat(201), TODAY)).toBe(false);
  });

  it("날짜가 비거나 오늘 뒤면 저장할 수 없다", () => {
    expect(canSave("GROOMING", "", "", "", TODAY)).toBe(false);
    expect(canSave("GROOMING", "", "2026-11-26", "", TODAY)).toBe(false);
    expect(canSave("GROOMING", "", "2026-11-24", "", TODAY)).toBe(true);
  });

  it("메모는 200자까지", () => {
    expect(canSave("GROOMING", "", TODAY, "가".repeat(201), TODAY)).toBe(false);
    expect(canSave("GROOMING", "", TODAY, "가".repeat(200), TODAY)).toBe(true);
  });
});

describe("데려온 사람 번호 (FR-VIS-004, #178)", () => {
  it("비우면 null, 아니면 숫자만", () => {
    expect(broughtByValue("  ")).toBeNull();
    expect(broughtByValue("010-1234 0000")).toBe("01012340000");
  });

  it("비었거나 숫자 9~11자리만 저장된다", () => {
    expect(isBroughtByValid("")).toBe(true);
    expect(isBroughtByValid("010-0000-0000")).toBe(true);
    expect(isBroughtByValid("010-12")).toBe(false);
    expect(isBroughtByValid("010-abcd-0000")).toBe(false);
    expect(canSave("GROOMING", "", TODAY, "", TODAY, "010-12")).toBe(false);
    expect(canSave("GROOMING", "", TODAY, "", TODAY, "010-0000-0000")).toBe(true);
  });

  it("번호를 적으면 나가기 경고 대상", () => {
    const blank = { service: "GROOMING" as const, vaccineTypeId: "", visitDate: TODAY, memo: "" };
    expect(isVisitDirty({ ...blank, broughtBy: "010" }, "GROOMING", TODAY)).toBe(true);
    expect(isVisitDirty({ ...blank, broughtBy: " " }, "GROOMING", TODAY)).toBe(false);
  });
});

describe("savedMessage", () => {
  it("정책 4-2 문구 그대로", () => {
    expect(savedMessage("VACCINE")).toBe("접종 기록을 저장했습니다. 다음 예정일을 다시 계산했습니다.");
    expect(savedMessage("GROOMING")).toBe("미용 기록을 저장했습니다. 다음 예정일을 다시 계산했습니다.");
  });
});

describe("isVisitDirty (나가기 경고, #243)", () => {
  const TODAY = "2026-11-25";
  const blank = { service: "VACCINE" as const, vaccineTypeId: "", visitDate: TODAY, memo: "" };
  it("처음 연 상태 그대로면 false (공백만 적은 메모도)", () => {
    expect(isVisitDirty(blank, "VACCINE", TODAY)).toBe(false);
    expect(isVisitDirty({ ...blank, memo: "  " }, "VACCINE", TODAY)).toBe(false);
  });
  it("구분 · 접종 종류 · 날짜 · 메모 중 하나라도 바꾸면 true", () => {
    expect(isVisitDirty({ ...blank, service: "GROOMING" }, "VACCINE", TODAY)).toBe(true);
    expect(isVisitDirty({ ...blank, vaccineTypeId: "1" }, "VACCINE", TODAY)).toBe(true);
    expect(isVisitDirty({ ...blank, visitDate: "2026-11-24" }, "VACCINE", TODAY)).toBe(true);
    expect(isVisitDirty({ ...blank, memo: "기침" }, "VACCINE", TODAY)).toBe(true);
  });
  it("예약에서 채워 연 접종 종류 · 날짜는 입력으로 보지 않는다 (#689)", () => {
    const opened = { ...blank, vaccineTypeId: "3", visitDate: "2026-11-24" };
    expect(isVisitDirty(opened, "VACCINE", "2026-11-24", "3")).toBe(false);
    expect(isVisitDirty({ ...opened, vaccineTypeId: "4" }, "VACCINE", "2026-11-24", "3")).toBe(true);
  });
});
