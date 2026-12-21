import { describe, expect, it } from "vitest";
import { addressSearchKeyword } from "./addressQuery";

describe("addressSearchKeyword", () => {
  it("앞뒤 공백 · 겹친 공백 · 쓸 수 없는 특수문자를 정리한다", () => {
    expect(addressSearchKeyword("  [왕십리로]   83-21 % ")).toBe("왕십리로 83-21");
  });

  it("정리한 값이 2자 미만이면 null", () => {
    expect(addressSearchKeyword("")).toBeNull();
    expect(addressSearchKeyword("  가 ")).toBeNull();
    expect(addressSearchKeyword("%=<>")).toBeNull();
    expect(addressSearchKeyword("성수")).toBe("성수");
  });
});
