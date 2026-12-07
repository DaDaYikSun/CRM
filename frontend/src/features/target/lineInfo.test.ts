import { describe, expect, it } from "vitest";
import { closesAfterSave, missedGuide, pagerSummary, processedDetail, tagText, nextGuardian } from "./lineInfo";

describe("closesAfterSave (저장 뒤 패널 닫기, #680 · PR #681 리뷰)", () => {
  it("결과 저장이고 저장한 보호자 패널이 열려 있으면 닫는다", () => {
    expect(closesAfterSave("저장했습니다.", 7, 7)).toBe(true);
  });

  it("저장 응답 전에 다른 보호자 패널을 열었으면 닫지 않는다 (그 입력을 지킴, FR-COM-003)", () => {
    expect(closesAfterSave("저장했습니다.", 7, 8)).toBe(false);
  });

  it("문자 보내기 · 같은 저장 다시 보냄(안내 문구 없음)이면 닫지 않는다", () => {
    expect(closesAfterSave(undefined, 7, 7)).toBe(false);
  });

  it("이미 닫혀 있으면 닫을 것이 없다", () => {
    expect(closesAfterSave("저장했습니다.", 7, null)).toBe(false);
  });
});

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

describe("processedDetail ('완료됨 · 결과 · 직원', SCR-S03-02)", () => {
  it("결과 · 직원 시간", () => {
    expect(processedDetail({ staffName: "데스크 직원", time: "10:12", result: "NO_ANSWER" })).toBe("전화 안 받음 · 데스크 직원 10:12");
  });
  it("문자 모의 발송만 했으면 결과 없이 직원 시간만", () => {
    expect(processedDetail({ staffName: "원장", time: "09:05", result: null })).toBe("원장 09:05");
  });
});

describe("pagerSummary (목록 아래 쪽 안내, SCR-S03-02)", () => {
  it("받은 줄의 범위와 전체 가구 수", () => {
    expect(pagerSummary({ items: Array(20).fill(0), page: 2, size: 20, total: 45 })).toBe("21–40 / 45가구 · 20개씩");
    expect(pagerSummary({ items: Array(5).fill(0), page: 3, size: 20, total: 45 })).toBe("41–45 / 45가구 · 20개씩");
  });
  it("마지막보다 큰 쪽이라 줄이 없어도 전체 가구 수는 남긴다 (#326)", () => {
    expect(pagerSummary({ items: [], page: 9, size: 20, total: 45 })).toBe("45가구 · 20개씩");
  });
});

describe("missedGuide (누락 탭 기준 안내, #415)", () => {
  it("설정한 누락 기준 일수를 넣는다", () => {
    expect(missedGuide(14)).toBe(
      "예정일에서 누락 기준이 지나도록 그 서비스로 오지 않은 아이입니다. 누락 기준은 지금 14일이고, 기준을 바꾸기 전에 잡힌 예정은 그때 기준으로 봅니다. 매일 0시에 판정합니다.",
    );
    expect(missedGuide(21)).toContain("지금 21일");
  });
});

describe("nextGuardian (#440)", () => {
  const line = (guardianId: number, done = false) => ({
    guardianId,
    guardianName: `보호자${guardianId}`,
    processedToday: done ? { staffName: "데스크", time: "10:00", result: null } : null,
  });
  it("저장한 줄 다음의 처리 안 한 보호자, 끝이면 앞에서부터", () => {
    expect(nextGuardian([line(1), line(2, true), line(3)], 1)).toEqual({ guardianId: 3, guardianName: "보호자3" });
    expect(nextGuardian([line(1), line(2), line(3)], 3)).toEqual({ guardianId: 1, guardianName: "보호자1" });
  });
  it("다 처리했으면 없다", () => {
    expect(nextGuardian([line(1), line(2, true)], 1)).toBeNull();
  });
});
