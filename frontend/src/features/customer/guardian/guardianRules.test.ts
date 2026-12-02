import { describe, expect, it } from "vitest";
import {
  buildGuardianPatch,
  formatPhone,
  patchLanded,
  PHOTO_FORMAT_MESSAGE,
  PHOTO_SIZE_MESSAGE,
  photoProblem,
  PHOTO_UPLOAD_FAILED,
  guardianFormErrors,
  holdLabel,
  insuranceFromSelect,
  insuranceLabel,
  insuranceToSelect,
  parseWeight,
  registrationNoChange,
  revertConfirmMessage,
  toggleTag,
  type GuardianFormState,
} from "./guardianRules";

const saved: GuardianFormState = {
  name: "김보호",
  phone: "01000000000",
  subPhone: "",
  preferredContact: "PHONE",
  tags: ["SENSITIVE"],
  contactTimeNote: "",
};

describe("S-06 보호자 수정", () => {
  it("바뀐 것이 없으면 요청을 보내지 않는다", () => {
    expect(buildGuardianPatch(saved, { ...saved, phone: "010-0000-0000" })).toBeNull();
  });

  it("바뀐 칸만 담고 번호는 숫자만 보낸다", () => {
    expect(buildGuardianPatch(saved, { ...saved, phone: "010-1111-2222", preferredContact: "" })).toEqual({
      phone: "01011112222",
      preferredContact: null,
    });
  });

  it("태그를 붙이고 메모를 넣으면 둘 다 담긴다", () => {
    const tags = toggleTag(saved.tags, "CONTACT_TIME");
    expect(tags).toEqual(["SENSITIVE", "CONTACT_TIME"]);
    expect(buildGuardianPatch(saved, { ...saved, tags, contactTimeNote: "오후 2시 이후" })).toEqual({
      tags,
      contactTimeNote: "오후 2시 이후",
    });
  });

  it("태그를 떼면 4가지 순서를 지키고 빈 이름 · 잘못된 번호는 오류", () => {
    expect(toggleTag(["NO_CONTACT", "SENSITIVE"], "NO_CONTACT")).toEqual(["SENSITIVE"]);
    const errors = guardianFormErrors({ ...saved, name: " ", phone: "123" });
    expect(errors.name).toBe("보호자 이름을(를) 입력해 주세요.");
    expect(errors.phone).toBeDefined();
  });
});

describe("문구 · 체중", () => {
  it("정책 4-2 문구 그대로", () => {
    expect(revertConfirmMessage("보리")).toBe(
      "보리의 무지개다리 표시를 되돌리면 연락 대상과 통계에 다시 들어가고, 이 아이 때문에 생긴 같은 집 연락 보류가 풀립니다.",
    );
    expect(holdLabel("2026-12-24")).toBe("2026-12-24까지 연락 보류");
  });

  it("체중은 소수 한 자리 · 0 초과 · 999.9 이하", () => {
    expect(parseWeight("")).toBeUndefined();
    expect(parseWeight("3.4")).toBe(3.4);
    expect(parseWeight("0")).toBeNull();
    expect(parseWeight("3.45")).toBeNull();
    expect(parseWeight("1000")).toBeNull();
  });

  it("전체 번호 표시", () => {
    expect(formatPhone("01000000000")).toBe("010-0000-0000");
  });
});

describe("S-07 아이 선택 항목 (#169)", () => {
  it("펫보험은 빈 값이 모름(null)이고 오가며 같은 값이 된다", () => {
    for (const v of [true, false, null]) expect(insuranceFromSelect(insuranceToSelect(v))).toBe(v);
    expect(insuranceLabel(null)).toBe("모름");
    expect(insuranceLabel(true)).toBe("가입");
    expect(insuranceLabel(false)).toBe("미가입");
  });

  it("등록번호는 바뀐 때만 보내고 공백을 떼며 비우면 null", () => {
    expect(registrationNoChange("D-1", " D-1 ")).toBeUndefined();
    expect(registrationNoChange(null, "  ")).toBeUndefined();
    expect(registrationNoChange("D-1", " D-2 ")).toBe("D-2");
    expect(registrationNoChange("D-1", "   ")).toBeNull();
  });
});

describe("사진 먼저 막기 (#322, POL-REG-007)", () => {
  it("사진만 실패 문구는 정책 4-2 그대로 (#347)", () => {
    expect(PHOTO_UPLOAD_FAILED).toBe("아이 정보는 저장했습니다. 사진은 올리지 못했습니다. 사진을 다시 골라 저장해 주세요.");
  });

  it("JPG · PNG 50MB까지만 통과, 안 되면 이유별 문구 (정책 4-2, #405)", () => {
    const MB = 1024 * 1024;
    expect(photoProblem({ type: "image/jpeg", size: 50 * MB })).toBeNull();
    expect(photoProblem({ type: "image/png", size: 1 })).toBeNull();
    expect(photoProblem({ type: "image/png", size: 50 * MB + 1 })).toBe(PHOTO_SIZE_MESSAGE);
    expect(photoProblem({ type: "image/heic", size: 1 })).toBe(PHOTO_FORMAT_MESSAGE);
    expect(photoProblem({ type: "image/gif", size: 1 })).toBe(PHOTO_FORMAT_MESSAGE);
    expect(photoProblem({ type: "image/svg+xml", size: 1 })).toBe(PHOTO_FORMAT_MESSAGE);
    expect(PHOTO_FORMAT_MESSAGE).toBe("JPG 또는 PNG 사진만 올릴 수 있습니다.");
    expect(PHOTO_SIZE_MESSAGE).toBe("사진은 50MB까지 올릴 수 있습니다.");
  });

  it("응답을 잃은 저장이 들어갔는지는 다시 읽은 값으로 본다", () => {
    const before = { name: "A", birthDate: "2020-01-01" };
    expect(patchLanded(before, { name: "B" }, { name: "B", birthDate: "2020-01-01" })).toBe(true);
    expect(patchLanded(before, { name: "B" }, before)).toBe(false);
    // 같은 날짜를 직접 입력만 했으면 들어갔는지 알 수 없다
    expect(patchLanded(before, { birthDate: "2020-01-01" }, before)).toBe(false);
  });
});
