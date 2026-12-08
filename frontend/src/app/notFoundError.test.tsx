// @vitest-environment jsdom
import { cleanup, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { ReactElement } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { NotFoundNotice } from "@/features/auth/ForbiddenNotice";
import ErrorPage from "./error";

// 없는 주소 · 화면 오류 안내 (#693)
const refresh = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh }) }));
const staff = vi.hoisted(() => ({ current: null as { role: string; name: string } | null }));
vi.mock("@/features/auth/staff", () => ({ getStaff: async () => staff.current }));

afterEach(cleanup);

/** 서버 컴포넌트(async)는 한 번 불러 나온 요소를 그린다 */
async function renderServer(el: ReactElement) {
  const inner = el.type as (props: unknown) => Promise<ReactElement>;
  render(await inner(el.props));
}

describe("없는 주소 (not-found)", () => {
  it("h1 안내와 역할의 첫 화면 버튼", async () => {
    staff.current = { role: "GROOMER", name: "미용사" };
    await renderServer(NotFoundNotice());
    expect(screen.getByRole("heading", { level: 1 }).textContent).toBe("없는 화면입니다. 주소를 확인해 주세요.");
    expect(screen.getByRole("link", { name: "미용으로 가기" }).getAttribute("href")).toBe("/grooming");
  });

  it("직원 정보가 없으면 버튼 없이 안내만", async () => {
    staff.current = null;
    await renderServer(NotFoundNotice());
    expect(screen.getByRole("heading", { level: 1 })).toBeTruthy();
    expect(screen.queryByRole("link")).toBeNull();
  });
});

describe("화면 오류 (error)", () => {
  it("조회 실패 문구와 [다시 시도]: 누르면 새로 받고 다시 그린다", async () => {
    const reset = vi.fn();
    render(<ErrorPage error={new Error("boom")} reset={reset} />);
    expect(screen.getByRole("heading", { level: 1 }).textContent).toBe("불러오지 못했습니다. 다시 시도해 주세요.");
    await userEvent.setup().click(screen.getByRole("button", { name: "다시 시도" }));
    expect(refresh).toHaveBeenCalled();
    expect(reset).toHaveBeenCalled();
  });
});
