// 최근 본 아이 (FR-SRCH-005, #442). 검색 미리보기에서 누른 아이를 최근 순으로 5명까지.
// 브라우저 저장소에 두지 않고 메모리에만 둔다: 로그아웃 · 세션 만료는 페이지를 새로 열어 지워지므로 다음 직원에게 남지 않는다 (개인정보)
import type { SearchItem } from "@/lib/api/search";

export const RECENT_MAX = 5;

/** 맨 앞에 넣고 같은 아이는 하나만, 5명까지 */
export function pushRecent(list: SearchItem[], item: SearchItem, max = RECENT_MAX): SearchItem[] {
  return [item, ...list.filter((i) => i.petId !== item.petId)].slice(0, max);
}

let recent: SearchItem[] = [];

export function getRecentPets(): SearchItem[] {
  return recent;
}

export function rememberPet(item: SearchItem): void {
  recent = pushRecent(recent, item);
}
