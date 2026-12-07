import { describe, expect, it } from "vitest";
import { charCount, clipChars } from "./text";

describe("charCount · clipChars (서버 codePointCount와 같게, #653)", () => {
  it("이모지는 한 글자로 센다", () => {
    expect(charCount("😀".repeat(200))).toBe(200);
    expect(charCount("가a😀")).toBe(3);
  });

  it("max를 넘는 뒷부분만 자르고 이모지를 반으로 쪼개지 않는다", () => {
    expect(clipChars("😀".repeat(201), 200)).toBe("😀".repeat(200));
    expect(clipChars("가나다", 200)).toBe("가나다");
  });
});
