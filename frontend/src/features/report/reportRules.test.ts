import { describe, expect, it } from "vitest";
import { formatHospitalPhone } from "@/lib/utils/phone";
import { pastDueNote, scheduleItemName, scheduleStatus, watermarkText } from "./reportRules";

describe("scheduleItemName", () => {
  it("접종은 종류 이름, 이름이 없으면 '접종', 미용은 '미용'", () => {
    expect(scheduleItemName({ serviceType: "VACCINE", vaccineTypeName: "종합백신" })).toBe("종합백신");
    expect(scheduleItemName({ serviceType: "VACCINE", vaccineTypeName: null })).toBe("접종");
    expect(scheduleItemName({ serviceType: "GROOMING", vaccineTypeName: null })).toBe("미용");
  });
});

describe("scheduleStatus (정책 4-4 S-10, 보호자용 '예정' · '지남'만)", () => {
  const today = "2026-11-30";
  it("저장된 누락 · 지난 예정일은 모두 '지남' (직원용 '누락' · '예정 지남'은 쓰지 않음)", () => {
    expect(scheduleStatus({ missed: true, dueDate: "2026-11-01" }, today)).toBe("지남");
    expect(scheduleStatus({ missed: false, dueDate: "2026-11-29" }, today)).toBe("지남");
  });
  it("오늘 · 앞으로의 예정일은 '예정'", () => {
    expect(scheduleStatus({ missed: false, dueDate: today }, today)).toBe("예정");
    expect(scheduleStatus({ missed: false, dueDate: "2026-12-10" }, today)).toBe("예정");
  });
});

describe("pastDueNote", () => {
  it("정책 4-4 문구에 하이픈 전화번호", () => {
    expect(pastDueNote(formatHospitalPhone("020000000"))).toBe("예정일이 지난 항목은 02-000-0000로 예약해 주세요.");
  });
});

describe("formatHospitalPhone (정책 4-3 형식)", () => {
  it("02 · 지역번호 · 010 · 8자리 대표번호", () => {
    expect(formatHospitalPhone("020000000")).toBe("02-000-0000");
    expect(formatHospitalPhone("0200000000")).toBe("02-0000-0000");
    expect(formatHospitalPhone("0310000000")).toBe("031-000-0000");
    expect(formatHospitalPhone("01000000000")).toBe("010-0000-0000");
    expect(formatHospitalPhone("15880000")).toBe("1588-0000");
  });
  it("규칙에 안 맞는 값은 그대로", () => {
    expect(formatHospitalPhone("123")).toBe("123");
    expect(formatHospitalPhone("02-000-0000")).toBe("02-000-0000");
  });
});

describe("watermarkText (#413)", () => {
  it("병원 이름이 있으면 병원 이름, 비면 서비스 이름", () => {
    expect(watermarkText("우리동물병원")).toBe("우리동물병원");
    expect(watermarkText("  ")).toBe("돌아올개 CRM");
    expect(watermarkText(null)).toBe("돌아올개 CRM");
  });
});
