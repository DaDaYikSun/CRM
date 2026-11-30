import { describe, expect, it } from "vitest";
import { changedFields, mergeDrafts } from "./mergeDrafts";

interface Item {
  id: number;
  name: string;
}
const idOf = (i: Item) => i.id;
const toDraft = (i: Item) => ({ name: i.name });

describe("목록 다시 불러오기 때 입력 칸 맞추기 (PR #256 리뷰)", () => {
  it("고친 줄은 남기고 고치지 않은 줄은 새 값으로", () => {
    const prev = [{ id: 1, name: "말티즈" }, { id: 2, name: "푸들" }];
    const drafts = { 1: { name: "말티즈" }, 2: { name: "토이 푸들" } }; // 2만 고침 (아직 저장 안 함)
    const next = [{ id: 1, name: "말티즈 (수정됨)" }, { id: 2, name: "푸들" }, { id: 3, name: "비숑" }];
    expect(mergeDrafts(prev, next, drafts, idOf, toDraft)).toEqual({
      1: { name: "말티즈 (수정됨)" },
      2: { name: "토이 푸들" },
      3: { name: "비숑" },
    });
  });

  it("처음 불러올 때는 모두 서버 값", () => {
    expect(mergeDrafts(null, [{ id: 1, name: "말티즈" }], {}, idOf, toDraft)).toEqual({ 1: { name: "말티즈" } });
  });

  it("저장한 줄은 서버 값이 초안과 같아져 새 값으로 맞춰진다", () => {
    const prev = [{ id: 1, name: "말티즈" }];
    expect(mergeDrafts(prev, [{ id: 1, name: "말티" }], { 1: { name: "말티" } }, idOf, toDraft)).toEqual({ 1: { name: "말티" } });
  });

  it("저장 응답으로 맞춘 줄은 서버가 다듬은 값이 그대로 남는다 (앞뒤 공백)", () => {
    // 직원 입력 " 말티 "를 서버가 "말티"로 저장 → 화면은 응답으로 초안을 바꾼 뒤 다시 불러온다
    const prev = [{ id: 1, name: "말티즈" }];
    const afterSave = { 1: toDraft({ id: 1, name: "말티" }) };
    const next = [{ id: 1, name: "말티" }];
    const merged = mergeDrafts(prev, next, afterSave, idOf, toDraft);
    expect(merged[1]).toEqual(toDraft(next[0])); // 초안 = 서버 값, '바뀜' 상태 없음
  });

  it("저장 뒤 비교 기준을 저장한 값으로 바꾸면, 다시 불러오는 사이 이전 값으로 되돌려 쓴 입력이 남는다", () => {
    // A → B 저장. 다시 불러오기가 끝나기 전에 직원이 다시 A로 입력
    const baseAfterSave = [{ id: 1, name: "B" }];
    const merged = mergeDrafts(baseAfterSave, [{ id: 1, name: "B" }], { 1: { name: "A" } }, idOf, toDraft);
    expect(merged[1]).toEqual({ name: "A" });
  });

  it("고친 줄도 안 고친 칸은 새 서버 값을 따른다 (다른 관리자가 숨김)", () => {
    type Row = { id: number; name: string; active: boolean };
    const toRow = (i: Row) => ({ name: i.name, active: i.active });
    const prev: Row[] = [{ id: 1, name: "푸들", active: true }];
    const next: Row[] = [{ id: 1, name: "푸들", active: false }];
    const merged = mergeDrafts(prev, next, { 1: { name: "토이 푸들", active: true } }, (r) => r.id, toRow);
    expect(merged[1]).toEqual({ name: "토이 푸들", active: false });
  });
});

describe("바꾼 칸만 보내기 (PR #256 리뷰)", () => {
  it("이름만 고치면 이름만", () => {
    expect(changedFields({ name: "토이 푸들", sortOrder: "2", isActive: true }, { name: "푸들", sortOrder: "2", isActive: true }))
      .toEqual({ name: "토이 푸들" });
  });

  it("안 바꿨으면 빈 값", () => {
    expect(changedFields({ name: "푸들" }, { name: "푸들" })).toEqual({});
  });
});
