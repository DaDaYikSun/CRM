import { describe, expect, it } from "vitest";
import {
  B04_COPY,
  fillTemplate,
  formatDueDate,
  hospitalNameError,
  hospitalPhoneError,
  insertAt,
  placeholderError,
  previewMessage,
  smsBytes,
  smsType,
  toHospitalInput,
} from "./messageTemplateForm";

const VACCINE = "[{병원 이름}] {아이 이름}의 {접종 종류} 접종 예정일은 {예정일}입니다. 방문 전 {병원 전화번호}로 예약해 주세요.";
const GROOMING = "[{병원 이름}] {아이 이름}의 다음 미용 예정일은 {예정일} 무렵입니다. 원하시는 날짜를 {병원 전화번호}로 알려 주세요.";

describe("B-04 문자 문구 (FR-ADM-008, POL-CNT-005, 정책 4-3)", () => {
  it("{아이 이름}이나 {예정일}이 빠지면 4-2 문구로 막는다", () => {
    expect(placeholderError(VACCINE)).toBeUndefined();
    expect(placeholderError("{아이 이름}의 접종")).toBe(B04_COPY.placeholderMissing);
    expect(placeholderError("{예정일}에 오세요")).toBe(B04_COPY.placeholderMissing);
    expect(placeholderError("")).toBe(B04_COPY.placeholderMissing);
  });

  it("칸 넣기는 고른 자리에 넣고 커서를 칸 뒤로 옮긴다", () => {
    expect(insertAt("안녕 반가워", 3, 3, "{아이 이름}")).toEqual({ text: "안녕 {아이 이름}반가워", caret: 10 });
    expect(insertAt("안녕 XX", 3, 5, "{예정일}")).toEqual({ text: "안녕 {예정일}", caret: 8 });
  });

  it("{예정일}은 월 · 일, 올해가 아니면 연도, 지났으면 (지남) (#227)", () => {
    expect(formatDueDate("2026-11-20", "2026-11-20")).toBe("11월 20일");
    expect(formatDueDate("2027-01-05", "2026-11-20")).toBe("2027년 1월 5일");
    expect(formatDueDate("2026-08-03", "2026-11-20")).toBe("8월 3일(지남)");
  });

  it("칸을 채우고 값 안의 글자는 다시 바꾸지 않는다", () => {
    expect(
      fillTemplate("{병원 이름} {아이 이름} {접종 종류}{예정일} {모르는 칸}", {
        hospitalName: "{아이 이름}병원",
        petName: "보리",
        vaccineTypeName: null,
        dueDate: "11월 27일",
        hospitalPhone: "02-000-0000",
      }),
    ).toBe("{아이 이름}병원 보리 11월 27일 {모르는 칸}");
  });

  it("예시 아이 '보리' 미리보기는 입력 중인 병원 정보와 하이픈 번호를 쓴다", () => {
    const hospital = { name: " 우리동물병원 ", phone: "02-000-0000" };
    expect(previewMessage(VACCINE, hospital, "2026-11-20")).toBe(
      "[우리동물병원] 보리의 종합백신 접종 예정일은 11월 27일입니다. 방문 전 02-000-0000로 예약해 주세요.",
    );
    expect(previewMessage(GROOMING, { name: "우리동물병원", phone: "15880000" }, "2026-12-30")).toBe(
      "[우리동물병원] 보리의 다음 미용 예정일은 2027년 1월 6일 무렵입니다. 원하시는 날짜를 1588-0000로 알려 주세요.",
    );
  });

  it("바이트 수로 단문(SMS) · 장문(LMS)을 나눈다 [제안 90바이트]", () => {
    expect(smsBytes("가a1")).toBe(4);
    expect(smsType("가".repeat(45))).toBe("단문(SMS)");
    expect(smsType("가".repeat(45) + "a")).toBe("장문(LMS)");
  });

  it("병원 정보: 비면 필수 문구, 번호에 숫자 · 하이픈 · 띄어쓰기 밖의 글자가 있으면 공통 문구, 보낼 때는 숫자만", () => {
    expect(hospitalNameError("  ")).toBe(B04_COPY.nameRequired);
    expect(hospitalNameError("우리동물병원")).toBeUndefined();
    expect(hospitalPhoneError(" - ")).toBe(B04_COPY.phoneRequired);
    expect(hospitalPhoneError("02-abc-0000")).toBe(B04_COPY.invalid);
    expect(hospitalPhoneError("02-000 0000")).toBeUndefined();
    expect(toHospitalInput({ name: " 우리동물병원 ", phone: "02-000-0000" })).toEqual({
      name: "우리동물병원",
      phone: "020000000",
    });
  });
});
