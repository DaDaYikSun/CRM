import { describe, expect, it } from "vitest";
import type { SearchItem } from "@/lib/api/search";
import { pushRecent } from "./recentPets";

const pet = (petId: number) => ({ petId, petName: `아이${petId}` }) as SearchItem;

describe("최근 본 아이 (#442)", () => {
  it("맨 앞에 넣고 같은 아이는 앞으로 옮기며 5명까지", () => {
    let list: SearchItem[] = [];
    for (const id of [1, 2, 3, 4, 5, 6]) list = pushRecent(list, pet(id));
    expect(list.map((p) => p.petId)).toEqual([6, 5, 4, 3, 2]);
    expect(pushRecent(list, pet(3)).map((p) => p.petId)).toEqual([3, 6, 5, 4, 2]);
  });
});
