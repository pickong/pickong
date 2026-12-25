import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import type { UseQueryOptions } from "@tanstack/react-query";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/shared/api/errors";
import type { LatLngBounds } from "@/shared/lib/geo";
import type { FeedPlace } from "../model";
import { postApi } from "./postApi";
import { useFeedPlacesInBounds } from "./queries";

const captured = vi.hoisted(() => ({
  options: null as UseQueryOptions<FeedPlace[]> | null,
  result: {} as Record<string, unknown>,
}));

vi.mock("@tanstack/react-query", async (load) => {
  const original = await load<typeof import("@tanstack/react-query")>();
  return {
    ...original,
    useQuery: (options: UseQueryOptions<FeedPlace[]>) => {
      captured.options = options;
      return captured.result;
    },
  };
});

/** 동네 하나 (약 1km) */
const neighborhood: LatLngBounds = { south: 37.5, west: 127.0, north: 37.51, east: 127.01 };
/** 한 변이 16km를 넘는 범위 (서버가 400 BOUNDS_TOO_LARGE로 거절) */
const tooWide: LatLngBounds = { south: 37.0, west: 126.5, north: 38.0, east: 127.5 };
const place = { place: { id: "p1" }, feedIds: ["f1"] } as unknown as FeedPlace;
const serverError = new ApiError(500, "INTERNAL_ERROR", "잠시 후 다시 시도해 주세요.");

function run(bounds: LatLngBounds | null, result: Record<string, unknown>) {
  captured.result = result;
  let out!: ReturnType<typeof useFeedPlacesInBounds>;
  function Probe() {
    out = useFeedPlacesInBounds(bounds);
    return null;
  }
  renderToStaticMarkup(createElement(Probe));
  return out;
}

afterEach(() => vi.restoreAllMocks());

describe("useFeedPlacesInBounds 실패 처리", () => {
  it("조회가 실패하면 빈 목록과 오류 상태를 돌려줌 (지도는 내 장소 핀만 그리고 안내를 띄움)", () => {
    const out = run(neighborhood, { data: undefined, isError: true });

    expect(out.data).toEqual([]);
    expect(out.isError).toBe(true);
  });

  it("같은 범위를 다시 불러오다 실패하면 받아 둔 핀은 유지", () => {
    const out = run(neighborhood, { data: [place], isError: true });

    expect(out.data).toEqual([place]);
    expect(out.isError).toBe(true);
  });

  it("서버 오류는 삼키지 않고 쿼리 오류로 올림 (자동 재시도 · 다시 시도 버튼의 대상)", async () => {
    vi.spyOn(postApi, "feedPlacesInBounds").mockRejectedValue(serverError);
    run(neighborhood, {});

    const queryFn = captured.options!.queryFn as (context: { signal: AbortSignal }) => Promise<FeedPlace[]>;
    await expect(queryFn({ signal: new AbortController().signal })).rejects.toBe(serverError);
  });

  it("너무 넓은 범위는 요청하지 않음 (400 BOUNDS_TOO_LARGE를 미리 막음)", () => {
    const out = run(tooWide, { data: [place], isError: false });

    expect(captured.options!.enabled).toBe(false);
    expect(out.data).toEqual([]);
  });

  it("새 범위를 받는 중일 때만 이전 결과(placeholder)로 봄. 조회하지 않는 범위에서는 기다리는 중이 아님", () => {
    const previous = { data: [place], isPlaceholderData: true };

    expect(run(neighborhood, previous).isPlaceholderData).toBe(true);
    expect(run(tooWide, previous).isPlaceholderData).toBe(false);
    expect(run(null, previous).isPlaceholderData).toBe(false);
  });

  it("범위가 없으면(내 장소만) 요청하지 않음", () => {
    const out = run(null, { data: [place], isError: false });

    expect(captured.options!.enabled).toBe(false);
    expect(out.data).toEqual([]);
  });
});
