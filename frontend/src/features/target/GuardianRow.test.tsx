// @vitest-environment jsdom
import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, expect, it } from "vitest";
import { GuardianRow } from "./GuardianRow";

afterEach(cleanup);

it("전체 탭 줄: 줄은 보호자 상세, 아이 이름은 아이 상세로 가는 링크 (#581)", () => {
  render(
    <GuardianRow
      line={{ guardianId: 7, name: "김보호", phoneLast4: "0000", noContact: false, nextDueDate: null,
        pets: [{ petId: 31, name: "초코", status: "ACTIVE" }, { petId: 32, name: "보리", status: "RAINBOW" }] }}
    />,
  );
  const row = screen.getByRole("link", { name: "김보호 0000" });
  expect(row.getAttribute("href")).toBe("/guardians/7");
  // 줄 링크는 태그 · 아이 · 무지개다리도 함께 읽는다 (PR #587 리뷰)
  const desc = document.getElementById(row.getAttribute("aria-describedby") ?? "");
  expect(desc?.textContent).toMatch(/초코.*보리.*무지개다리/);
  expect(screen.getByRole("link", { name: "초코" }).getAttribute("href")).toBe("/pets/31");
  expect(screen.getByRole("link", { name: "보리" }).getAttribute("href")).toBe("/pets/32");
});
