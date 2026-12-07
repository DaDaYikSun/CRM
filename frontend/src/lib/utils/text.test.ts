import { describe, expect, it } from "vitest";
import { charCount, clipChars } from "./text";

describe("charCount (서버 codePointCount와 같게, #653)", () => {
  it("이모지는 한 글자로 센다", () => {
    expect(charCount("😀".repeat(200))).toBe(200);
    expect(charCount("가a😀")).toBe(3);
  });
});

describe("clipChars: 넘으면 새로 들어온 부분만 자른다 (#653, PR #658 리뷰)", () => {
  it("max 안이면 그대로", () => {
    expect(clipChars("", "가나다", 200)).toBe("가나다");
    expect(clipChars("", "😀".repeat(200), 200)).toBe("😀".repeat(200));
  });

  it("끝에 붙이면 넘는 뒷부분을 자르고 이모지를 반으로 쪼개지 않는다", () => {
    expect(clipChars("", "😀".repeat(201), 200)).toBe("😀".repeat(200));
    expect(clipChars("가".repeat(199), "가".repeat(199) + "😀😀😀", 200)).toBe("가".repeat(199) + "😀");
  });

  it("맨 앞이나 가운데에 붙여도 기존 글은 남는다", () => {
    const prev = "나".repeat(199);
    expect(clipChars(prev, "가".repeat(200) + prev, 200)).toBe("가" + prev);
    expect(clipChars("앞뒤", "앞" + "😀".repeat(300) + "뒤", 200)).toBe("앞" + "😀".repeat(198) + "뒤");
  });

  it("선택한 부분을 바꿔 붙이면 바뀐 부분은 빠지고 남는 칸만큼 들어간다", () => {
    const prev = "가".repeat(100) + "나".repeat(100); // 200자에서 '나' 100자를 골라 '다' 150자로 바꿈
    expect(clipChars(prev, "가".repeat(100) + "다".repeat(150), 200)).toBe("가".repeat(100) + "다".repeat(100));
  });
});
