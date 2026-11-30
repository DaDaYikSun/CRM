import { describe, expect, it } from "vitest";
import { PHONE_CHECK_COPY, guardianHref, phoneBannerMessage, staleMessage } from "./phoneCheckRules";

describe("번호 확인 배너 (FR-CUS-006, POL-REG-008)", () => {
  const stale = { phoneStatus: "OK" as const, phoneCheckedAt: "2025-10-02", phoneCheckNeeded: true };

  it("마지막 확인 후 1년이 지나면 정책 4-2 '번호 확인' 문구에 날짜를 넣는다", () => {
    expect(phoneBannerMessage(stale, "DESK")).toBe("번호를 확인해 주세요 (마지막 확인: 2025-10-02)");
    expect(staleMessage("2025-10-02")).toBe("번호를 확인해 주세요 (마지막 확인: 2025-10-02)");
  });

  it("번호 오류면 오류 문구가 먼저다", () => {
    expect(phoneBannerMessage({ ...stale, phoneStatus: "WRONG" }, "ADMIN")).toBe(
      "번호 오류로 표시된 보호자입니다. 새 번호를 확인해 주세요.",
    );
    expect(PHONE_CHECK_COPY.wrong).toBe("번호 오류로 표시된 보호자입니다. 새 번호를 확인해 주세요.");
  });

  it("서버가 필요 없다고 하면(정확히 1년인 날 포함) 배너가 없다", () => {
    expect(phoneBannerMessage({ ...stale, phoneCheckNeeded: false }, "DESK")).toBeNull();
  });

  it("미용사에게는 배너가 없다 (SCR-S07-05)", () => {
    expect(phoneBannerMessage(stale, "GROOMER")).toBeNull();
    expect(phoneBannerMessage({ ...stale, phoneStatus: "WRONG" }, "GROOMER")).toBeNull();
  });

  it("[번호 수정]은 S-06 보호자 상세로 간다", () => {
    expect(guardianHref(7)).toBe("/guardians/7");
  });
});
