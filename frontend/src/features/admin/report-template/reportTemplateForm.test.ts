import { describe, expect, it } from "vitest";
import type { ReportTemplate } from "@/lib/api/admin";
import {
  TEMPLATE_COPY,
  minusMonths,
  periodMonths,
  PERIOD_OPTIONS,
  periodValue,
  previewReport,
  sectionError,
  titleError,
  toInput,
  careLines,
  careNoteError,
} from "./reportTemplateForm";

const base: ReportTemplate = {
  title: "{아이 이름}의 일정 요약",
  sections: { petInfo: true, nextSchedules: true, history: true, contactSummary: true },
  historyMonths: 12,
  footerNote: "아래 안내",
  careNote: null,
};

describe("reportTemplateForm (B-05, FR-ADM-009, POL-RPT-001)", () => {
  it("빈 제목 · 항목 0개는 저장 막음 (정책 4-2)", () => {
    expect(titleError({ ...base, title: "  " })).toBe(TEMPLATE_COPY.titleRequired);
    expect(titleError(base)).toBeUndefined();
    const none = { petInfo: false, nextSchedules: false, history: false, contactSummary: false };
    expect(sectionError({ ...base, sections: none })).toBe(TEMPLATE_COPY.sectionRequired);
    expect(sectionError({ ...base, sections: { ...none, history: true } })).toBeUndefined();
  });

  it("보낼 때 앞뒤 공백을 지우고 빈 아래 안내는 null", () => {
    expect(toInput({ ...base, title: " 제목 ", footerNote: "  " })).toMatchObject({ title: "제목", footerNote: null });
  });

  it("지난 이력 기간: 최근 1년 · 최근 2년 · 전체 셋만, 전체는 null (POL-RPT-001)", () => {
    expect(periodMonths(periodValue(null))).toBeNull();
    expect(periodMonths(periodValue(24))).toBe(24);
    expect(PERIOD_OPTIONS.map((o) => o.label)).toEqual(["최근 1년", "최근 2년", "전체"]);
  });

  it("달 빼기는 그달 마지막 날로 맞춘다 (LocalDate.minusMonths와 같게)", () => {
    expect(minusMonths("2026-11-24", 12)).toBe("2025-11-24");
    expect(minusMonths("2026-03-31", 1)).toBe("2026-02-28");
    expect(minusMonths("2026-01-15", 1)).toBe("2025-12-15");
  });

  it("미리보기는 고른 대로: 제목 칸 채움, 끈 항목 null, 기간 안 이력만", () => {
    const one = previewReport({ ...base, sections: { ...base.sections, petInfo: false } });
    expect(one.title).toBe("보리의 일정 요약");
    expect(one.sections.petInfo).toBeNull();
    expect(one.sections.history).toHaveLength(1);
    expect(previewReport({ ...base, historyMonths: 24 }).sections.history).toHaveLength(2);
    expect(previewReport({ ...base, historyMonths: null }).sections.history).toHaveLength(3);
    expect(previewReport({ ...base, footerNote: "" }).footerNote).toBeNull();
    // 병원 공통 진료 · 상담 · 홈케어 안내 (#413): 앞뒤 공백 지움, 비면 null
    expect(previewReport({ ...base, careNote: " 산책 뒤 발 닦기 " }).careNote).toBe("산책 뒤 발 닦기");
    expect(toInput({ ...base, careNote: "   " }).careNote).toBeNull();
  });

  it("병원 정보는 B-04에서 정한 값을 쓰고, 없으면 예시 값 (POL-RPT-001, #180)", () => {
    const hospital = { name: "다다익선 동물병원", phone: "0200000000" };
    expect(previewReport(base, hospital).hospital).toEqual(hospital);
    expect(previewReport(base).hospital.name).toBe("우리동물병원");
  });
});

describe("careNoteError (병원 공통 안내 500자 · 5줄까지, PR #420 리뷰)", () => {
  it("5줄까지는 통과, 6줄이면 값 형식 오류", () => {
    expect(careNoteError({ ...base, careNote: Array(5).fill("가").join("\n") })).toBeUndefined();
    expect(careNoteError({ ...base, careNote: Array(6).fill("가").join("\n") })).toBe("입력한 값을 확인해 주세요.");
  });
  it("감기는 줄도 센다: 50자마다 한 줄, 합쳐 5줄까지 (PR #420 리뷰)", () => {
    expect(careLines("가".repeat(250))).toBe(5);
    expect(careNoteError({ ...base, careNote: "가".repeat(250) })).toBeUndefined();
    expect(careNoteError({ ...base, careNote: "가".repeat(251) })).toBe("입력한 값을 확인해 주세요.");
    // 100자 줄 5개 = 10줄 → 오류 (줄바꿈 5줄이어도)
    expect(careNoteError({ ...base, careNote: Array(5).fill("가".repeat(100)).join("\n") })).toBe("입력한 값을 확인해 주세요.");
  });
  it("줄바꿈은 서버 \\R과 같게 U+2028 · CRLF도 센다", () => {
    expect(careLines(Array(6).fill("가").join("\u2028"))).toBe(6);
    expect(careLines(Array(5).fill("가").join("\r\n"))).toBe(5);
  });
  it("글자는 서버처럼 코드 포인트로 센다: 이모지 포함 250자(5줄)는 통과, 251자는 오류", () => {
    expect(careNoteError({ ...base, careNote: "가".repeat(249) + "🐶" })).toBeUndefined();
    expect(careNoteError({ ...base, careNote: "가".repeat(250) + "🐶" })).toBe("입력한 값을 확인해 주세요.");
    expect(careNoteError({ ...base, careNote: null })).toBeUndefined();
  });
});
