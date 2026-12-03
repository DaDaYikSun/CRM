import { describe, expect, it } from "vitest";
import { PET_COPY, cardPhotoUrl, dueBar, progressLabel, lastPage, phoneBannerMessage, recordedTime, scheduleBadge, showsPhoneBanner, siblingTabLabel, speciesPrefix, householdTabs } from "./petRules";

describe("scheduleBadge", () => {
  it("저장된 누락이면 날짜와 상관없이 누락", () => {
    expect(scheduleBadge(true, "2026-12-30", "2026-11-27")).toBe("missed");
  });
  it("누락이 아니고 예정일이 지났으면 예정 지남", () => {
    expect(scheduleBadge(false, "2026-11-26", "2026-11-27")).toBe("late");
  });
  it("오늘이거나 앞이면 배지 없음", () => {
    expect(scheduleBadge(false, "2026-11-27", "2026-11-27")).toBeNull();
    expect(scheduleBadge(false, "2026-12-01", "2026-11-27")).toBeNull();
  });
});

describe("표시 규칙", () => {
  it("시간은 HH:mm", () => {
    expect(recordedTime("2026-11-24T10:12:00+09:00")).toBe("10:12");
  });
  it("마지막 쪽은 최소 1", () => {
    expect(lastPage(0, 20)).toBe(1);
    expect(lastPage(21, 20)).toBe(2);
  });
  it("상태 배지 글자는 정책 4-2 그대로", () => {
    expect([PET_COPY.active, PET_COPY.birthEstimated, PET_COPY.late, PET_COPY.missed, PET_COPY.converted]).toEqual([
      "재방문 관리 중",
      "생년월일 추정",
      "예정 지남",
      "누락",
      "전환",
    ]);
  });
});

describe("phoneBannerMessage (번호 확인 배너, #170)", () => {
  const g = { phoneStatus: "OK" as const, phoneCheckedAt: "2025-10-02", phoneCheckNeeded: false };
  it("1년이 지났으면 마지막 확인 날짜와 함께 (정책 4-2 '번호 확인')", () => {
    expect(phoneBannerMessage({ ...g, phoneCheckNeeded: true })).toBe("번호를 확인해 주세요 (마지막 확인: 2025-10-02)");
  });
  it("번호 오류면 그 문구가 먼저 (정책 4-2 '번호 오류 보호자 방문')", () => {
    expect(phoneBannerMessage({ ...g, phoneStatus: "WRONG", phoneCheckNeeded: true })).toBe(
      "번호 오류로 표시된 보호자입니다. 새 번호를 확인해 주세요.",
    );
  });
  it("확인할 필요가 없으면 배너 없음", () => {
    expect(phoneBannerMessage(g)).toBeNull();
  });
});

describe("cardPhotoUrl", () => {
  const url = "/api/pets/3/photo?v=a";
  it("사진이 있으면 그 주소", () => {
    expect(cardPhotoUrl(url, false, null)).toBe(url);
  });
  it("사진이 없으면 null", () => {
    expect(cardPhotoUrl(null, false, null)).toBeNull();
  });
  it("미용사는 부르지 않는다 (사진 GET 403)", () => {
    expect(cardPhotoUrl(url, true, null)).toBeNull();
  });
  it("이 주소를 못 불러왔으면 null, 새 사진 주소는 다시 부른다", () => {
    expect(cardPhotoUrl(url, false, url)).toBeNull();
    expect(cardPhotoUrl("/api/pets/3/photo?v=b", false, url)).toBe("/api/pets/3/photo?v=b");
  });
});

describe("showsPhoneBanner (미용사 배너 숨김, #170 · #325)", () => {
  it("데스크 · 관리자에게는 배너를 띄운다", () => {
    expect(showsPhoneBanner("DESK")).toBe(true);
    expect(showsPhoneBanner("ADMIN")).toBe(true);
  });
  it("미용사에게는 배너가 없다 (번호 오류여도)", () => {
    expect(showsPhoneBanner("GROOMER")).toBe(false);
  });
});

describe("siblingTabLabel (S-07 같은 집 탭, #412)", () => {
  it("무지개다리면 지금 보는 탭 · 형제 탭 모두 '(무지개다리)'를 붙인다", () => {
    expect(siblingTabLabel("보리", "RAINBOW")).toBe("보리 (무지개다리)");
    expect(siblingTabLabel("보리", "ACTIVE")).toBe("보리");
  });
});

describe("speciesPrefix (아이 상세 동물 종류, #414)", () => {
  it("강아지는 붙이지 않고, 고양이 · 기타는 붙인다", () => {
    expect(speciesPrefix("DOG", null)).toBeNull();
    expect(speciesPrefix("CAT", null)).toBe("고양이");
    expect(speciesPrefix("OTHER", "토끼")).toBe("기타(토끼)");
  });
});

describe("householdTabs (같은 집 아이 탭 순서, QA)", () => {
  it("어느 아이를 보든 등록 순(pet_id)으로 같은 순서", () => {
    const koko = { petId: 1, name: "코코" };
    const maru = { petId: 2, name: "마루" };
    const mungchi = { petId: 3, name: "뭉치" };
    expect(householdTabs(maru, [koko, mungchi]).map((p) => p.name)).toEqual(["코코", "마루", "뭉치"]);
    expect(householdTabs(koko, [maru, mungchi]).map((p) => p.name)).toEqual(["코코", "마루", "뭉치"]);
  });
});

describe("접종 진행 · 남은 날 (#443)", () => {
  it("기초가 남으면 점으로, 아니면 올해 횟수", () => {
    expect(progressLabel({ primaryTotal: 3, primaryDone: 2, thisYear: 2 })).toBe("기초 3회 중 2회 ●●○");
    expect(progressLabel({ primaryTotal: null, primaryDone: null, thisYear: 8 })).toBe("올해 8회");
    expect(progressLabel(undefined)).toBeNull();
  });

  it("30일 전부터 차고, 예정일에 가득, 지나면 빨강", () => {
    expect(dueBar("2026-12-31", "2026-12-01")).toEqual({ days: 30, fill: 0, over: false, label: "30일 남음" });
    expect(dueBar("2026-12-16", "2026-12-01")).toMatchObject({ fill: 0.5, label: "15일 남음" });
    expect(dueBar("2026-12-01", "2026-12-01")).toMatchObject({ fill: 1, over: false, label: "오늘" });
    expect(dueBar("2026-11-28", "2026-12-01")).toMatchObject({ fill: 1, over: true, label: "3일 지남" });
  });
});
