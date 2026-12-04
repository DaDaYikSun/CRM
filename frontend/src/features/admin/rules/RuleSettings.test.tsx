// @vitest-environment jsdom
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { getCoatIntervals, getVaccineRules, saveVaccineRules } from "@/lib/api/admin";
import { RuleSettings } from "./RuleSettings";

// B-02 저장 전 확인 창 (정책 4-2 '주기 규칙 저장 확인', #250 · #317, PR #350 리뷰 → #368)
vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn(), back: vi.fn() }) }));
vi.mock("@/lib/api/admin", () => ({
  getVaccineRules: vi.fn(),
  getCoatIntervals: vi.fn(),
  saveVaccineRules: vi.fn(),
  saveCoatIntervals: vi.fn(),
}));

beforeEach(() => {
  vi.mocked(getVaccineRules).mockResolvedValue([
    {
      vaccineType: { vaccineTypeId: 1, code: "DHPPL", name: "종합백신", isMajor: true, isActive: true },
      rules: [
        { vaccineRuleId: 10, phase: "PRIMARY", ageFromDays: 42, ageToDays: 120, intervalDays: 14, doseCount: 5, note: null },
      ],
    },
  ]);
  vi.mocked(getCoatIntervals).mockResolvedValue([]);
  vi.mocked(saveVaccineRules).mockResolvedValue({ recalculatedPetCount: 0 });
});

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

/** 간격을 고치고 [접종 규칙 저장]을 눌러 확인 창을 띄운다 */
async function openConfirm() {
  const user = userEvent.setup();
  render(<RuleSettings />);
  const interval = await screen.findByLabelText("종합백신 기초접종 간격(일)");
  await user.clear(interval);
  await user.type(interval, "21");
  await user.click(screen.getByRole("button", { name: "접종 규칙 저장" }));
  return { user, dialog: screen.getByRole("alertdialog") };
}

describe("RuleSettings 저장 확인 창 (B-02)", () => {
  it("[저장]을 눌러야 확인 창이 뜨고, 그 전에는 저장 API를 부르지 않는다", async () => {
    const { dialog } = await openConfirm();
    expect(dialog).toBeTruthy();
    expect(saveVaccineRules).not.toHaveBeenCalled();
  });

  it("확인 창에서 [저장]이면 저장 API를 한 번 부른다", async () => {
    const { user, dialog } = await openConfirm();
    await user.click(within(dialog).getByRole("button", { name: "저장" }));
    await waitFor(() => expect(saveVaccineRules).toHaveBeenCalledTimes(1));
    const [groups] = vi.mocked(saveVaccineRules).mock.calls[0];
    expect(groups[0].rules[0].intervalDays).toBe(21);
  });

  it("확인 창에서 [취소]면 창이 닫히고 저장 API를 부르지 않는다", async () => {
    const { user, dialog } = await openConfirm();
    await user.click(within(dialog).getByRole("button", { name: "취소" }));
    expect(screen.queryByRole("alertdialog")).toBeNull();
    expect(saveVaccineRules).not.toHaveBeenCalled();
  });

  it("확인 창에서 Esc면 창이 닫히고 저장 API를 부르지 않는다", async () => {
    const { user } = await openConfirm();
    await user.keyboard("{Escape}");
    expect(screen.queryByRole("alertdialog")).toBeNull();
    expect(saveVaccineRules).not.toHaveBeenCalled();
  });
});

describe("RuleSettings 탭 (B-02, #580)", () => {
  it("처음에는 [접종 규칙]만 보이고, [미용 기본 간격]을 누르면 그 부분만 보인다", async () => {
    const user = userEvent.setup();
    render(<RuleSettings />);
    await screen.findByLabelText("종합백신 기초접종 간격(일)");
    expect(screen.getByRole("tab", { name: "접종 규칙" }).getAttribute("aria-selected")).toBe("true");
    expect(screen.getByRole("button", { name: "접종 규칙 저장" })).toBeTruthy();
    expect(screen.queryByRole("button", { name: "미용 간격 저장" })).toBeNull();

    await user.click(screen.getByRole("tab", { name: "미용 기본 간격" }));
    expect(screen.getByRole("button", { name: "미용 간격 저장" })).toBeTruthy();
    expect(screen.queryByRole("button", { name: "접종 규칙 저장" })).toBeNull();
  });

  it("다른 탭에 갔다 돌아와도 입력이 남고, 방향키로 탭을 옮긴다", async () => {
    const user = userEvent.setup();
    render(<RuleSettings />);
    const interval = await screen.findByLabelText("종합백신 기초접종 간격(일)");
    await user.clear(interval);
    await user.type(interval, "21");
    screen.getByRole("tab", { name: "접종 규칙" }).focus();
    await user.keyboard("{ArrowRight}");
    expect(document.activeElement).toBe(screen.getByRole("tab", { name: "미용 기본 간격" }));
    await user.keyboard("{Home}");
    expect(screen.getByRole("tab", { name: "접종 규칙" }).getAttribute("aria-selected")).toBe("true");
    expect((screen.getByLabelText("종합백신 기초접종 간격(일)") as HTMLInputElement).value).toBe("21");
  });
});
