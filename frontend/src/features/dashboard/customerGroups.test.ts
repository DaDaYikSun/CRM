import { describe, expect, it } from "vitest";
import { groupFigures, riskMoreNote } from "./customerGroups";

describe("고객 그룹 (#332)", () => {
  it("단골 · 일반 · 휴면 순서로 서버 숫자를 그대로 준다", () => {
    expect(groupFigures({ loyal: 2, regular: 5, dormant: 7 }).map((f) => [f.label, f.count])).toEqual([
      ["단골", 2], ["일반", 5], ["휴면", 7],
    ]);
  });
  it("목록이 전체보다 짧을 때만 안내한다", () => {
    expect(riskMoreNote(25, 20)).toBe("25마리 중 오래 지난 20마리만 보입니다.");
    expect(riskMoreNote(3, 3)).toBeNull();
  });
});
