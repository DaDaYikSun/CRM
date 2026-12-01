import { describe, expect, it } from "vitest";
import { isAgeRangeInvalid, isInvalid, RULE_COPY, toInt, toText } from "./ruleForm";

describe("ruleForm (B-02 · B-03, POL-ERR-006)", () => {
  it("비었거나 0 이하면 틀림", () => {
    expect(isInvalid("")).toBe(true);
    expect(isInvalid("  ")).toBe(true);
    expect(isInvalid("0")).toBe(true);
    expect(isInvalid("-3")).toBe(true);
    expect(isInvalid("14")).toBe(false);
  });

  it("정수가 아니면 틀림", () => {
    expect(isInvalid("1.5")).toBe(true);
    expect(isInvalid("abc")).toBe(true);
  });

  it("끝 나이 · 횟수는 비어도 된다 (끝 없음 · 계속 반복)", () => {
    expect(isInvalid("", true)).toBe(false);
    expect(isInvalid("0", true)).toBe(true);
  });

  it("글자와 숫자를 오간다", () => {
    expect(toInt(" 30 ")).toBe(30);
    expect(toInt("")).toBeNull();
    expect(toText(null)).toBe("");
    expect(toText(8)).toBe("8");
  });

  it("끝 나이 ≤ 시작 나이면 구간 오류, 값 오류가 먼저 · 끝 나이 비움은 보지 않음 (POL-ERR-006, #317)", () => {
    expect(isAgeRangeInvalid("56", "56")).toBe(true);
    expect(isAgeRangeInvalid("56", "40")).toBe(true);
    expect(isAgeRangeInvalid("56", "57")).toBe(false);
    expect(isAgeRangeInvalid("56", "")).toBe(false); // 마지막 구간
    expect(isAgeRangeInvalid("0", "-1")).toBe(false); // RULE_VALUE_INVALID가 먼저
    expect(isAgeRangeInvalid("", "10")).toBe(false);
  });

  it("B-02 안내 · 확인 창 문구는 정책 4-2 · 4-4 그대로", () => {
    expect(RULE_COPY.rulesConfirm).toBe(
      "저장하면 이 규칙을 쓰는 아이들의 아직 오지 않은 예정일을 다시 계산합니다. 연락 대상 목록도 함께 바뀝니다. 저장할까요?",
    );
    expect(RULE_COPY.ageRangeInvalid).toBe("끝 나이가 시작 나이보다 커야 저장할 수 있습니다. 끝 나이를 다시 입력해 주세요.");
    expect(RULE_COPY.rulesGuide).toBe(
      "규칙을 바꾸면 아직 오지 않은 예정일만 다시 계산합니다. 지난 예정일과 누락 판정·통계는 그대로 둡니다. 단, '주요 접종' 표시를 바꾸면 지난 기간 통계도 다시 셉니다.",
    );
    expect(RULE_COPY.majorGuide).toBe(
      "'주요 접종'만 접종 재방문율과 접종 누락률에 들어갑니다. 표시를 바꾸면 지난 기간 숫자도 바뀐 표시로 다시 셉니다. 주요 접종이 아닌 종류(심장사상충 · 구충 제외)는 맞은 기록이 있는 아이에게만 예정을 만들므로, 표시를 바꾸면 기록 없는 아이의 아직 오지 않은 예정이 새로 생기거나 없어집니다.",
    );
  });
});
