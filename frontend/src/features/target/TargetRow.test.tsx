// @vitest-environment jsdom
import { cleanup, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, expect, it, vi } from "vitest";
import type { TargetLine } from "@/lib/api/target";
import { TargetRow } from "./TargetRow";

afterEach(cleanup);

const line: TargetLine = {
  guardianId: 7,
  guardianName: "김보호",
  phoneLast4: "0000",
  preferredContact: "PHONE",
  tags: [],
  contactTimeNote: null,
  nextContactDate: null,
  processedToday: null,
  pets: [{ petId: 31, name: "초코", items: [], moreItems: [] }],
};

it("이름은 상세로 가는 링크, 줄 버튼은 연락 패널을 연다 (#564)", async () => {
  const onClick = vi.fn();
  render(<TargetRow line={line} today="2026-12-04" selected={false} panelId="p" onClick={onClick} />);

  expect(screen.getByRole("link", { name: "김보호" }).getAttribute("href")).toBe("/guardians/7");
  expect(screen.getByRole("link", { name: "초코" }).getAttribute("href")).toBe("/pets/31");

  const row = screen.getByRole("button", { name: "김보호 0000" });
  expect(row.getAttribute("aria-expanded")).toBe("false");
  // 선호 연락 · 예정 칸이 줄 버튼 설명으로 읽힌다 (PR #565 리뷰)
  const described = row.getAttribute("aria-describedby")!.split(" ").map((id) => document.getElementById(id)?.textContent);
  expect(described).toEqual(["선호 연락 전화", "초코"]);
  await userEvent.click(row);
  expect(onClick).toHaveBeenCalledOnce();
});
