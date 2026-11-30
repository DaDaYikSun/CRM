import { describe, expect, it } from "vitest";
import { processedDetail, tagText } from "./lineInfo";

describe("tagText (주의 태그 글자, FR-TGT-004)", () => {
  it("태그 이름은 보호자 상세와 같은 글자", () => {
    expect(tagText("NO_CONTACT", null)).toBe("연락 원치 않음");
    expect(tagText("SMS_ONLY", null)).toBe("문자만");
  });
  it("'연락 선호 시간'은 메모를 붙이고, 메모가 없으면 이름만", () => {
    expect(tagText("CONTACT_TIME", "오후 2시 이후")).toBe("연락 선호 시간: 오후 2시 이후");
    expect(tagText("CONTACT_TIME", null)).toBe("연락 선호 시간");
  });
});

describe("processedDetail ('처리됨 · 결과 · 직원', SCR-S03-02)", () => {
  it("결과 · 직원 시간", () => {
    expect(processedDetail({ staffName: "데스크 직원", time: "10:12", result: "NO_ANSWER" })).toBe("전화 안 받음 · 데스크 직원 10:12");
  });
  it("문자 모의 발송만 했으면 결과 없이 직원 시간만", () => {
    expect(processedDetail({ staffName: "원장", time: "09:05", result: null })).toBe("원장 09:05");
  });
});
