import { describe, expect, it } from "vitest";
import { pageWindow, pagerState } from "./Pagination";

describe("pagerState (#549)", () => {
  it("전체 0 · 10건은 한 쪽뿐이라 넘길 곳이 없다", () => {
    expect(pagerState(1, 0, 10)).toEqual({ prev: null, next: null, last: 1 });
    expect(pagerState(1, 10, 10)).toEqual({ prev: null, next: null, last: 1 });
  });

  it("11건이면 2쪽: 첫 쪽은 [다음]만, 마지막 쪽은 [이전]만", () => {
    expect(pagerState(1, 11, 10)).toEqual({ prev: null, next: 2, last: 2 });
    expect(pagerState(2, 11, 10)).toEqual({ prev: 1, next: null, last: 2 });
  });

  it("마지막보다 큰 쪽이면 [이전]은 마지막 쪽으로 (#326)", () => {
    expect(pagerState(5, 11, 10)).toEqual({ prev: 2, next: null, last: 2 });
  });

  it("조회 실패로 전체 수를 모르면 2쪽 이상에서 [이전]만 남긴다", () => {
    expect(pagerState(3, null, 10)).toEqual({ prev: 2, next: null, last: null });
    expect(pagerState(1, null, 10)).toEqual({ prev: null, next: null, last: null });
  });
});

describe("pageWindow (#599)", () => {
  it("지금 쪽을 가운데 둔 5개, 앞 · 뒤 끝에서는 끝에 붙인다", () => {
    expect(pageWindow(1, 7)).toEqual([1, 2, 3, 4, 5]);
    expect(pageWindow(5, 7)).toEqual([3, 4, 5, 6, 7]);
    expect(pageWindow(7, 7)).toEqual([3, 4, 5, 6, 7]);
    expect(pageWindow(4, 9)).toEqual([2, 3, 4, 5, 6]);
  });

  it("쪽이 5개보다 적으면 있는 만큼만", () => {
    expect(pageWindow(1, 2)).toEqual([1, 2]);
    expect(pageWindow(3, 3)).toEqual([1, 2, 3]);
  });
});
