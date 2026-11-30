// 목록을 다시 불러올 때 입력 칸을 맞추는 규칙 (B-03 선택지, PR #256 리뷰).
// 칸마다 본다: 직원이 고친 칸(이전 서버 값과 다른 칸)은 그대로 두고, 고치지 않은 칸 · 새 줄은 새 서버 값으로 채운다.
// 그래서 한 줄을 저장하고 다시 불러와도 다른 줄의 저장 안 한 입력이 사라지지 않고,
// 고친 줄도 안 고친 칸(예: 다른 관리자가 바꾼 '사용')은 새 값을 따른다.
export function mergeDrafts<T, D extends object>(
  prevItems: T[] | null,
  nextItems: T[],
  drafts: Record<number, D>,
  idOf: (item: T) => number,
  toDraft: (item: T) => D,
): Record<number, D> {
  const prev = new Map((prevItems ?? []).map((item) => [idOf(item), item]));
  return Object.fromEntries(
    nextItems.map((item) => {
      const id = idOf(item);
      const before = prev.get(id);
      const draft = drafts[id];
      const fresh = toDraft(item);
      if (before === undefined || draft === undefined) return [id, fresh];
      const old = toDraft(before);
      const keys = Object.keys(fresh) as (keyof D)[];
      return [id, Object.fromEntries(keys.map((k) => [k, draft[k] === old[k] ? fresh[k] : draft[k]])) as D];
    }),
  );
}

/** 초안에서 바꾼 칸만 (PATCH는 보낸 칸만 바꾼다). 오래 열어 둔 화면이 다른 관리자가 바꾼 칸을 되돌리지 않게 (PR #256 리뷰) */
export function changedFields<D extends object>(draft: D, base: D): Partial<D> {
  const keys = Object.keys(base) as (keyof D)[];
  return Object.fromEntries(keys.filter((k) => draft[k] !== base[k]).map((k) => [k, draft[k]])) as Partial<D>;
}
