import { describe, expect, it } from "vitest";
import { scheduleItemName, scheduleStatus } from "./reportRules";

describe("scheduleItemName", () => {
  it("접종은 종류 이름, 이름이 없으면 '접종', 미용은 '미용'", () => {
    expect(scheduleItemName({ serviceType: "VACCINE", vaccineTypeName: "종합백신" })).toBe("종합백신");
    expect(scheduleItemName({ serviceType: "VACCINE", vaccineTypeName: null })).toBe("접종");
    expect(scheduleItemName({ serviceType: "GROOMING", vaccineTypeName: null })).toBe("미용");
  });
});

describe("scheduleStatus", () => {
  const today = "2026-11-30";
  it("저장된 누락이 먼저다 (다시 계산하지 않음)", () => {
    expect(scheduleStatus({ missed: true, dueDate: "2026-12-10" }, today)).toBe("누락");
  });
  it("누락 판정 전 지난 예정일은 '예정 지남'", () => {
    expect(scheduleStatus({ missed: false, dueDate: "2026-11-29" }, today)).toBe("예정 지남");
  });
  it("오늘 · 앞으로의 예정일은 빈칸", () => {
    expect(scheduleStatus({ missed: false, dueDate: today }, today)).toBe("");
  });
});
