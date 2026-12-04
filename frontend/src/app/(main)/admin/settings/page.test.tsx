// @vitest-environment jsdom
import { cleanup, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import SettingsPage from "./page";

// B-03 탭 (#547). 세 부분은 입력 칸 하나짜리로 바꿔 탭 동작만 본다
vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn(), back: vi.fn() }) }));
vi.mock("@/features/admin/rules/ThresholdSettings", () => ({ ThresholdSettings: () => <input aria-label="기준값 칸" /> }));
vi.mock("@/features/admin/rules/ReservationSettingsForm", () => ({ ReservationSettingsForm: () => <input aria-label="예약 칸" /> }));
vi.mock("@/features/admin/rules/OptionSettings", () => ({ OptionSettings: () => <input aria-label="선택지 칸" /> }));

afterEach(cleanup);

describe("B-03 기준값 · 선택지 탭", () => {
  it("처음에는 [기준값]만 보이고, 누른 탭의 내용만 보인다", async () => {
    const user = userEvent.setup();
    render(<SettingsPage />);
    expect(screen.getByRole("tab", { name: "기준값" }).getAttribute("aria-selected")).toBe("true");
    expect(screen.getByRole("tabpanel").contains(screen.getByLabelText("기준값 칸"))).toBe(true);

    await user.click(screen.getByRole("tab", { name: "선택지" }));
    expect(screen.getByRole("tab", { name: "선택지" }).getAttribute("aria-selected")).toBe("true");
    expect(screen.getByRole("tabpanel").contains(screen.getByLabelText("선택지 칸"))).toBe(true);
  });

  it("다른 탭에 갔다 돌아와도 입력이 남는다", async () => {
    const user = userEvent.setup();
    render(<SettingsPage />);
    await user.type(screen.getByLabelText("기준값 칸"), "21");
    await user.click(screen.getByRole("tab", { name: "예약 설정" }));
    await user.click(screen.getByRole("tab", { name: "기준값" }));
    expect((screen.getByLabelText("기준값 칸") as HTMLInputElement).value).toBe("21");
  });

  it("방향키 · Home · End로 탭을 옮기고 포커스도 따라간다", async () => {
    const user = userEvent.setup();
    render(<SettingsPage />);
    screen.getByRole("tab", { name: "기준값" }).focus();
    await user.keyboard("{ArrowLeft}");
    expect(document.activeElement).toBe(screen.getByRole("tab", { name: "선택지" }));
    expect(screen.getByRole("tab", { name: "선택지" }).getAttribute("aria-selected")).toBe("true");
    await user.keyboard("{Home}");
    expect(document.activeElement).toBe(screen.getByRole("tab", { name: "기준값" }));
    await user.keyboard("{ArrowRight}");
    expect(screen.getByRole("tab", { name: "예약 설정" }).getAttribute("aria-selected")).toBe("true");
    expect(screen.getByRole("tab", { name: "예약 설정" }).getAttribute("tabindex")).toBe("0");
  });
});
