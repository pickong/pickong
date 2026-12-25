import { afterEach, describe, expect, it, vi } from "vitest";
import { mapGridZoom } from "./gridZoom";

afterEach(() => vi.unstubAllEnvs());

describe("mapGridZoom", () => {
  it("GL 지도의 줌은 반올림한 정수로 쓴다", () => {
    vi.stubEnv("NEXT_PUBLIC_NAVER_MAP_GL", "1");
    expect([14.4, 14.5, 15, 15.49].map(mapGridZoom)).toEqual([14, 15, 15, 15]);
  });

  it("래스터 지도는 타일이 256px라 같은 축척의 GL 줌보다 1 크므로 1을 뺀다", () => {
    vi.stubEnv("NEXT_PUBLIC_NAVER_MAP_GL", "");
    vi.stubEnv("NEXT_PUBLIC_NAVER_MAP_STYLE_ID", "");
    expect([15, 16].map(mapGridZoom)).toEqual([14, 15]);
  });
});
