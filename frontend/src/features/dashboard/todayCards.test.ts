import { describe, expect, it } from "vitest";
import { doneRatio, targetsHref, todayCards } from "./todayCards";

describe("todayCards", () => {
  it("summary 값을 다시 세지 않고 그대로 보여 준다", () => {
    const cards = todayCards({
      today: { total: 12, done: 5 },
      week: { total: 30, done: 7 },
      missed: 3,
      todayHouseholds: { total: 0, done: 0 },
      weekHouseholds: { total: 4, done: 1 },
    });
    expect(cards.map((c) => [c.tab, c.value])).toEqual([
      ["today", "12마리 중 5마리 완료"],
      ["week", "30마리 중 7마리 완료"],
      ["missed", "3마리"],
    ]);
    // 이번 주 카드만 집 단위 한 줄 (#446)
    expect(cards.map((c) => c.note)).toEqual([null, "이번 주 대상 4집 중 1집 완료", null]);
  });

  it("대상이 0이어도 숫자로 보인다", () => {
    const cards = todayCards({
      today: { total: 0, done: 0 },
      week: { total: 0, done: 0 },
      missed: 0,
      todayHouseholds: { total: 0, done: 0 },
      weekHouseholds: { total: 4, done: 1 },
    });
    expect(cards.map((c) => c.value)).toEqual([
      "0마리 중 0마리 완료",
      "0마리 중 0마리 완료",
      "0마리",
    ]);
  });

  it("진행 막대는 보인 숫자(처리 / 대상)로만 길이를 낸다. 누락 카드는 막대가 없다", () => {
    const cards = todayCards({
      today: { total: 12, done: 3 },
      week: { total: 0, done: 0 },
      missed: 4,
      todayHouseholds: { total: 0, done: 0 },
      weekHouseholds: { total: 4, done: 1 },
    });
    expect(cards.map((c) => c.progress)).toEqual([0.25, 0, null]);
    expect(doneRatio({ total: 2, done: 5 })).toBe(1);
  });

  it("카드는 연락 대상 목록의 같은 탭으로 간다", () => {
    expect(targetsHref("missed")).toBe("/targets?tab=missed");
  });
});
