import { describe, expect, it } from "vitest";
import { WRONG_NUMBER_COPY, lastWrongNumberPage, wrongNumberHref } from "./wrongNumbers";

describe("번호 오류 보호자 모음 (FR-DASH-004)", () => {
  it("문구는 정책 4-4 · POL-ERR-008 그대로", () => {
    expect(WRONG_NUMBER_COPY.guide).toBe("다음 방문 때 아이 상세에 번호 확인 배너가 뜹니다");
    expect(WRONG_NUMBER_COPY.empty).toBe("아직 기록이 없습니다.");
  });

  it("줄을 누르면 S-06 보호자 상세로 간다", () => {
    expect(wrongNumberHref(9)).toBe("/guardians/9");
  });

  it("20개씩 쪽 수: 0건은 1쪽, 21건은 2쪽", () => {
    expect(lastWrongNumberPage(0, 20)).toBe(1);
    expect(lastWrongNumberPage(20, 20)).toBe(1);
    expect(lastWrongNumberPage(21, 20)).toBe(2);
  });
});
