import { describe, expect, it } from "vitest";
import { formatPhone } from "./phone";

describe("formatPhone (S-04 · S-06 번호 표시, #636)", () => {
  it("02 번호는 두 자리 지역번호로 자른다", () => {
    expect(formatPhone("0212345678")).toBe("02-1234-5678");
    expect(formatPhone("021234567")).toBe("02-123-4567");
  });

  it("휴대폰 · 다른 지역번호", () => {
    expect(formatPhone("01000000000")).toBe("010-0000-0000");
    expect(formatPhone("0311234567")).toBe("031-123-4567");
  });
});
