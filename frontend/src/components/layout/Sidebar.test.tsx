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
});
