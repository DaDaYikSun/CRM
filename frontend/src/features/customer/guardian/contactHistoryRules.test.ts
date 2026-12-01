import { describe, expect, it } from "vitest";
import type { ContactHistoryItem } from "@/lib/api/contact";
import { CONTACT_HISTORY_COLUMNS, CONTACT_HISTORY_EMPTY, contactHistoryCells, lastPage, pageToShowInstead } from "./contactHistoryRules";

const row = (over: Partial<ContactHistoryItem>): ContactHistoryItem => ({
  kind: "CONTACT", id: 1, date: "2026-11-30", summary: "", memo: null, staffName: "김데스크",
  recordedAt: "2026-11-30T10:00:00", edited: false, editable: true, converted: false, mockSms: false,
  petName: "초코", method: "PHONE", talkedWith: "SELF", result: "NO_ANSWER", itemName: "종합백신", ...over,
});

describe("연락 기록 표 규칙", () => {
  it("빈 상태 문구는 정책 4-2 공통 문구", () => {
    expect(CONTACT_HISTORY_EMPTY).toBe("아직 기록이 없습니다.");
  });

  it("21건이면 2쪽", () => {
    expect(lastPage(21, 20)).toBe(2);
    expect(lastPage(20, 20)).toBe(1);
    expect(lastPage(0, 20)).toBe(1);
  });

  it("범위를 넘은 쪽은 마지막 쪽으로, 0건이면 그대로 빈 상태", () => {
    expect(pageToShowInstead({ items: [], page: 9, size: 20, total: 21 })).toBe(2);
    expect(pageToShowInstead({ items: [], page: 1, size: 20, total: 0 })).toBeNull();
    expect(pageToShowInstead({ items: [], page: 2, size: 20, total: 21 })).toBeNull();
  });

  it("SCR-S06-02 7열, 같은 아이 접종 · 미용 줄은 항목 이름으로 나뉜다", () => {
    expect(CONTACT_HISTORY_COLUMNS).toEqual(["날짜", "아이 · 항목", "방법", "통화한 사람", "결과", "메모", "기록 직원"]);
    expect(contactHistoryCells(row({ memo: "저녁에 다시" }))).toEqual(
      ["2026-11-30", "초코 · 종합백신", "전화", "본인", "전화 안 받음", "저녁에 다시", "김데스크"]);
    expect(contactHistoryCells(row({ itemName: "미용" }))[1]).toBe("초코 · 미용");
  });

  it("문자는 통화한 사람 '-', 결과 없이 모의 발송만 한 줄은 '모의 발송', 빈 메모는 '-'", () => {
    const sms = contactHistoryCells(row({ method: "SMS", talkedWith: null, result: null, mockSms: true }));
    expect(sms.slice(2, 6)).toEqual(["문자", "-", "모의 발송", "-"]);
    expect(contactHistoryCells(row({ method: "SMS", talkedWith: null, result: "BOOKED" }))[4]).toBe("예약함");
    expect(contactHistoryCells(row({ result: null }))[4]).toBe("-");
  });
});
