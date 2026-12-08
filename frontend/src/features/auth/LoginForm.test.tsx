// @vitest-environment jsdom
import { cleanup, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { CurrentStaff } from "@/lib/api/auth";
import { LoginForm } from "./LoginForm";

// 로그인 뒤 이동 (FR-AUTH-001 · 003, #167). 이동 경로를 항상 '/'로 바꾸는 버그를 기존 테스트가 못 잡아 더했다 (#695)
const replace = vi.fn();
const refresh = vi.fn();
const login = vi.fn<(loginId: string, password: string) => Promise<CurrentStaff>>();
vi.mock("next/navigation", () => ({ useRouter: () => ({ replace, refresh }) }));
vi.mock("@/lib/api/auth", () => ({ login: (id: string, pw: string) => login(id, pw) }));

beforeEach(() => {
  replace.mockReset();
  refresh.mockReset();
  login.mockReset();
});
afterEach(cleanup);

async function submitAs(role: CurrentStaff["role"], next: string | null) {
  login.mockResolvedValue({ staffId: 1, name: "김데스크", role, mustChangePassword: false });
  render(<LoginForm next={next} />);
  const user = userEvent.setup();
  await user.type(screen.getByLabelText("아이디"), "desk");
  await user.type(screen.getByLabelText("비밀번호"), "pw");
  await user.click(screen.getByRole("button", { name: "로그인" }));
}

describe("LoginForm 로그인 뒤 이동", () => {
  it("돌아갈 주소가 없으면 역할의 첫 화면으로 간다", async () => {
    await submitAs("DESK", null);
    expect(login).toHaveBeenCalledWith("desk", "pw");
    expect(replace).toHaveBeenCalledWith("/dashboard");
    expect(refresh).toHaveBeenCalled();
  });

  it("미용사의 첫 화면은 미용 목록이다", async () => {
    await submitAs("GROOMER", null);
    expect(replace).toHaveBeenCalledWith("/grooming");
  });

  it("만료돼서 왔으면 보던 화면(next)으로 돌아간다", async () => {
    await submitAs("DESK", "/targets?tab=all");
    expect(replace).toHaveBeenCalledWith("/targets?tab=all");
  });
});
