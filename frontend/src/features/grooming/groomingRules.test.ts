import { describe, expect, it } from "vitest";
import { intervalBasisLabel } from "./groomingRules";

describe("intervalBasisLabel (POL-CYC-002 · 003)", () => {
  it("중앙값 / 기본 간격", () => {
    expect(intervalBasisLabel("MEDIAN")).toBe("최근 미용 간격의 중앙값");
    expect(intervalBasisLabel("DEFAULT")).toBe("털 유형 기본 간격");
  });
});
