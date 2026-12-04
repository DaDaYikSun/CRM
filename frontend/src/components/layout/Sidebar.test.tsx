// @vitest-environment jsdom
import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { menuFor } from "@/features/auth/access";
import { Sidebar } from "./Sidebar";

// 사이드바 '관리자' 묶음 제목 · 선택된 메뉴 (SCR-COM-02, #381)
vi.mock("next/navigation", () => ({ usePathname: () => "/admin/rules" }));
afterEach(cleanup);

describe("Sidebar", () => {
  it("관리자에게만 '관리자' 묶음 제목을 한 번 그린다", () => {
    render(<Sidebar items={menuFor("ADMIN")} />);
    expect(screen.getAllByText("관리자")).toHaveLength(1);
    expect(screen.getByRole("link", { name: "주기 규칙" }).getAttribute("aria-current")).toBe("page");
    cleanup();
    render(<Sidebar items={menuFor("DESK")} />);
    expect(screen.queryByText("관리자")).toBeNull();
  });

  it("메뉴 이름 앞 이모티콘은 보이되 화면 읽기에서는 빠진다 (#543)", () => {
    render(<Sidebar items={menuFor("DESK")} />);
    const link = screen.getByRole("link", { name: "대시보드" });
    expect(link.textContent).toContain("📊");
    expect(link.querySelector('[aria-hidden="true"]')?.textContent).toBe("📊");
  });

  it("로고는 homeHref가 있으면 그 첫 화면 링크다 (#416)", () => {
    render(<Sidebar items={menuFor("GROOMER")} homeHref="/grooming" />);
    expect(screen.getByRole("link", { name: "돌아올개 CRM" }).getAttribute("href")).toBe("/grooming");
    cleanup();
    render(<Sidebar />);
    expect(screen.queryByRole("link", { name: "돌아올개 CRM" })).toBeNull();
  });
});
