import { keepPreviousData, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import type { LatLng, LatLngBounds } from "@/shared/lib/geo";
import { clusterZoomParam, isPlaceBoundsQueryAllowed, placeBoundsCacheKey, quantizePlaceBounds } from "../boundsQuery";
import { FILTER_CATEGORIES } from "../categories";
import { DEFAULT_PIN_COLORS } from "../pinColors";
import { addressSearchKeyword } from "../addressQuery";
import { isSearchablePlaceQuery } from "../placeSearchQuery";
import { roundSearchCenter } from "../searchCenter";
import type { PlaceCategory, PlaceCluster, PlacesInBounds, SystemPlaces } from "../model";
import { addressApi, mapCategoryApi, pinColorApi, placeApi, savedPlaceApi, type SavePlacesInput, type UpdateSavedPlacesInput } from "./placeApi";

export const placeKeys = {
  all: ["places"] as const,
  details: () => [...placeKeys.all, "detail"] as const,
  detail: (id: string) => [...placeKeys.details(), id] as const,
  search: (q: string, center: LatLng | null = null) => [...placeKeys.all, "search", q, center] as const,
  addressSearch: (keyword: string) => ["addresses", "search", keyword] as const,
  bounds: () => [...placeKeys.all, "bounds"] as const,
  clusters: () => [...placeKeys.all, "cluster"] as const,
  inBounds: (key: string, category: PlaceCategory | null, zoom?: number) => [...placeKeys.bounds(), key, category, zoom ?? null] as const,
  /** 내 지도의 SYSTEM 장소. zoom이 null이면 모든 장소, 아니면 그 줌 격자의 대표 후보 */
  system: (key: string, category: PlaceCategory | null, zoom: number | null) => [...placeKeys.bounds(), "system", key, category, zoom] as const,
  inCluster: (id: string, category: PlaceCategory | null) => [...placeKeys.clusters(), id, category] as const,
  saved: () => ["saved-places"] as const,
  mapCategories: () => ["me", "map-categories"] as const,
  pinColors: () => ["me", "pin-colors"] as const,
};

/** 내 지도 카테고리 칩 (불러오기 전에는 기본값) */
export const useMapCategories = () =>
  useQuery({ queryKey: placeKeys.mapCategories(), queryFn: mapCategoryApi.get, placeholderData: FILTER_CATEGORIES });

export function useSaveMapCategories() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: mapCategoryApi.save,
    onSuccess: (categories) => qc.setQueryData(placeKeys.mapCategories(), categories),
  });
}

/** 지도 핀 색 설정: 저장 핀 · 시스템 핀 (불러오기 전에는 기본 색) */
export const usePinColors = () =>
  useQuery({ queryKey: placeKeys.pinColors(), queryFn: pinColorApi.get, placeholderData: DEFAULT_PIN_COLORS });

/** 핀 색 설정 저장. { saved } 또는 { system }처럼 바꿀 쪽만 넘깁니다. */
export function useSavePinColors() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: pinColorApi.save,
    onSuccess: (colors) => qc.setQueryData(placeKeys.pinColors(), colors),
  });
}

/** 내 지도·저장 목록·일정 후보가 함께 쓰는 저장 장소 데이터 (지도와 목록은 같은 데이터) */
export const useSavedPlaces = (enabled = true, refetchOnMount?: "always") =>
  useQuery({ queryKey: placeKeys.saved(), queryFn: savedPlaceApi.list, enabled, refetchOnMount });

const NO_PLACES: PlacesInBounds = { places: [], clusters: [] };
const NO_SYSTEM_PLACES: SystemPlaces = { representative: false, cells: [] };
const categoryFilter = (category: PlaceCategory | "ALL") => (category === "ALL" ? null : category);

/**
 * 조회할 지도 범위.
 * - 소수 셋째 자리(~100m)로 넓혀 동일·근접 영역은 캐시·중복 요청을 막습니다.
 * - 가로·세로 15km를 넘는 광역은 조회하지 않습니다(null).
 */
function boundsToQuery(bounds: LatLngBounds | null) {
  const quantized = bounds && isPlaceBoundsQueryAllowed(bounds) ? quantizePlaceBounds(bounds) : null;
  return { quantized, key: quantized ? placeBoundsCacheKey(quantized) : "none" };
}

/** 지도 조회 공통: 새 범위를 불러오는 동안에는 이전 결과를 잠시 유지합니다. */
const MAP_QUERY = { placeholderData: keepPreviousData, staleTime: 60_000, refetchOnWindowFocus: true } as const;

/**
 * 지도 범위 안의 장소와 묶음.
 * AbortSignal로 이전 요청을 취소해, 빠른 이동 시 늦은 응답이 최신 목록을 덮지 않습니다.
 * zoom: 묶는 칸 크기를 정하는 화면 줌(shared/map의 mapGridZoom). 없으면 서버가 범위 크기로 정합니다.
 */
export function usePlacesInBounds(
  bounds: LatLngBounds | null,
  category: PlaceCategory | "ALL" = "ALL",
  options: { zoom?: number } = {},
) {
  const { quantized, key } = boundsToQuery(bounds);
  const zoom = clusterZoomParam(options.zoom);
  const filter = { category: categoryFilter(category) };
  const result = useQuery({
    ...MAP_QUERY,
    queryKey: placeKeys.inBounds(key, filter.category, zoom),
    queryFn: ({ signal }) => placeApi.inBounds(quantized!, { ...filter, zoom }, signal),
    enabled: !!quantized,
  });
  // 광역·미준비 구간에서는 이전 동네 핀을 그대로 두지 않습니다.
  return { ...result, data: (quantized && result.data) || NO_PLACES };
}

/**
 * 내 지도에 그릴 SYSTEM 장소. 내가 저장한 장소는 저장 핀으로 그리므로 뺍니다.
 * - representativeZoom을 주면 그 줌(shared/map의 mapGridZoom)의 격자 칸마다 대표 후보
 * - null이면 범위 안의 모든 장소. 서버가 이름순 500곳까지만 돌려주므로 빽빽한 곳은 일부가 빠질 수 있습니다
 * 두 방식을 한 조회로 두어, 줌이 바뀌어 방식이 달라질 때도 새 결과가 올 때까지 이전 장소를 그대로 보여 줍니다.
 * isPlaceholderData가 true면 이전 조건의 결과입니다.
 */
export function useSystemPlaces(
  bounds: LatLngBounds | null,
  category: PlaceCategory | "ALL",
  representativeZoom: number | null,
) {
  const { quantized, key } = boundsToQuery(bounds);
  const filter = { category: categoryFilter(category) };
  const result = useQuery({
    ...MAP_QUERY,
    queryKey: placeKeys.system(key, filter.category, representativeZoom),
    queryFn: async ({ signal }): Promise<SystemPlaces> => {
      if (representativeZoom !== null) {
        return { representative: true, cells: await placeApi.representatives(quantized!, { ...filter, zoom: representativeZoom }, signal) };
      }
      const places = await placeApi.listInBounds(quantized!, { ...filter, system: true, excludeSaved: true }, signal);
      return { representative: false, cells: places.map((place) => [{ place, tier: 1 }]) };
    },
    enabled: !!quantized,
  });
  return {
    ...result,
    data: (quantized && result.data) || NO_SYSTEM_PLACES,
    isPlaceholderData: !!quantized && result.isPlaceholderData,
  };
}

/** 한 묶음에 든 장소 목록. 묶음을 열었을 때만 조회합니다. */
export function usePlacesInCluster(cluster: PlaceCluster | null, category: PlaceCategory | "ALL" = "ALL") {
  const filter = { category: categoryFilter(category) };
  return useQuery({
    queryKey: placeKeys.inCluster(cluster?.id ?? "none", filter.category),
    queryFn: ({ signal }) => placeApi.listInBounds(cluster!.bounds, filter, signal),
    enabled: !!cluster,
    staleTime: 60_000,
    refetchOnWindowFocus: true,
  });
}

export const usePlaceDetail = (id: string) =>
  useQuery({ queryKey: placeKeys.detail(id), queryFn: ({ signal }) => placeApi.detail(id, signal) });

/**
 * 장소 이름 검색. center(지도 중심)를 주면 가까운 곳이 먼저입니다(#430 · #521).
 * 중심은 약 100m 단위로 반올림해 캐시 키와 요청에 씁니다(searchCenter.ts).
 */
export const usePlaceSearch = (q: string, center: LatLng | null = null) => {
  const rounded = roundSearchCenter(center);
  return useQuery({
    queryKey: placeKeys.search(q, rounded),
    queryFn: ({ signal }) => placeApi.search(q, rounded, signal),
    // 비었거나 자음 한 글자(ㅂ)면 보내지 않습니다 (#432). 화면은 isSingleInitialConsonant로 안내를 보여 줍니다
    enabled: isSearchablePlaceQuery(q),
    staleTime: 60_000,
  });
};

/**
 * 주소 검색 (#629). 서버와 같은 규칙으로 정리한 검색어가 2자 미만이면 보내지 않습니다(addressQuery.ts).
 * 주소는 거의 바뀌지 않아 오래 둡니다.
 */
export const useAddressSearch = (q: string) => {
  const keyword = addressSearchKeyword(q) ?? "";
  return useQuery({
    queryKey: placeKeys.addressSearch(keyword),
    queryFn: ({ signal }) => addressApi.search(keyword, signal),
    enabled: keyword !== "",
    staleTime: 10 * 60_000,
    retry: false,
  });
};

/** 고른 주소의 위치. 고를 때 한 번만 부르므로 캐시하지 않습니다 (좌표제공 API 호출 제한) */
export const useLocateAddress = () => useMutation({ mutationFn: addressApi.locate });

/** 저장 장소가 바뀌면 영향받는 데이터: 저장 목록, 장소 상세, 컬렉션 장소 수 */
function useInvalidateSaved() {
  const qc = useQueryClient();
  return () =>
    Promise.all([
      qc.invalidateQueries({ queryKey: placeKeys.saved() }),
      qc.invalidateQueries({ queryKey: placeKeys.all }),
      qc.invalidateQueries({ queryKey: ["collections"] }),
    ]);
}

export function useSavePlaces() {
  const invalidate = useInvalidateSaved();
  return useMutation({ mutationFn: (input: SavePlacesInput) => savedPlaceApi.save(input), onSuccess: invalidate });
}

export function useUpdateSavedPlaces() {
  const invalidate = useInvalidateSaved();
  return useMutation({ mutationFn: (input: UpdateSavedPlacesInput) => savedPlaceApi.update(input), onSuccess: invalidate });
}

export function useDeleteSavedPlaces() {
  const invalidate = useInvalidateSaved();
  return useMutation({ mutationFn: (ids: string[]) => savedPlaceApi.remove(ids), onSuccess: invalidate });
}

/** 내 장소 만들기: 내 지도에 함께 저장되므로 저장 목록 · 장소 데이터를 다시 받습니다 (#312) */
export function useCreateCustomPlace() {
  const invalidate = useInvalidateSaved();
  return useMutation({ mutationFn: placeApi.createCustom, onSuccess: invalidate });
}
