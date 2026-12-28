import { http } from "@/shared/api/http";
import type { LatLng, LatLngBounds } from "@/shared/lib/geo";
import type { AddressSearchResult, MapPlace, PlaceCandidate, PlaceCategory, PlacesInBounds, SavedPlace, SavedPlacePhoto, SavedPlaceSourceType, SaveResult, VisitStatus } from "../model";
import type { PinColors } from "../pinColors";
import type { AddressLocationDto, AddressSearchDto, PinColorsDto, PinColorsUpdateDto, PlaceDetailDto, PlaceDto, PlacesInBoundsDto, RepresentativePlacesDto, SavedPlaceDto, SavedPlacePhotoDto } from "./dto";
import { toAddressSearchResult, toPlace, toPlaceDetail, toPinColors, toPlacesInBounds, toRepresentativeCells, toSavedPlace, toSavedPlacePhoto } from "./mapper";

/**
 * POST /places 내 장소 만들기 (#312). 내 장소는 항상 비공개라 공개 범위를 보내지 않고,
 * 사진은 만든 뒤 저장 장소 사진(POST /saved-places/{id}/photos)으로 올립니다.
 */
export interface CreateCustomPlaceInput {
  name: string;
  lat: number;
  lng: number;
  description: string;
  category: PlaceCategory;
}

export interface SavePlacesInput {
  placeIds: string[];
  /** 백엔드가 아직 받지 않아 늘 빈 목록입니다(값이 있으면 400). 컬렉션 담기는 저장 뒤 POST /collections/{id}/items로 합니다 (#548) */
  collectionIds: [];
  source?: { type: SavedPlaceSourceType; refId: string | null; label: string };
}

export interface UpdateSavedPlacesInput {
  ids: string[];
  visitStatus?: VisitStatus;
}

/**
 * 지도 범위 조회 조건.
 * system: true면 출처가 SYSTEM인 장소만, false면 SYSTEM이 아닌 장소만. 없으면 전체
 * excludeSaved: true면 내가 저장한 장소를 뺍니다 (묶음 개수에서도 빠집니다)
 */
export interface PlaceBoundsFilter {
  category: PlaceCategory | null;
  system?: boolean;
  excludeSaved?: boolean;
}

/** 묶음 조회 조건. zoom: 화면의 지도 줌(mapGridZoom). 묶는 칸 크기를 줌으로 정합니다. 없으면 서버가 범위 크기로 정합니다 */
export interface PlaceMapFilter extends PlaceBoundsFilter {
  zoom?: number;
}

const boundsQuery = (b: LatLngBounds, { category, system, excludeSaved }: PlaceBoundsFilter) => ({
  bbox: [b.west, b.south, b.east, b.north].join(","),
  ...(category && { category }),
  ...(system !== undefined && { system: String(system) }),
  ...(excludeSaved && { excludeSaved: "true" }),
});

export const placeApi = {
  /**
   * 장소 이름 검색 (common 5.20, #430). center(지도 중심)를 주면 가까운 곳이 먼저입니다(1km 묶음 안에서 이름이 잘 맞는 순, #521).
   * 백엔드는 BACKEND_URL + MEMBER_MAP_BACKEND=1일 때만 쓰고(장소 상세와 같은 그룹, src/proxy.ts), 그 밖에는 mock입니다.
   */
  search: async (q: string, center: LatLng | null = null, signal?: AbortSignal) =>
    (await http.get<PlaceDto[]>("/places/search", {
      query: { q, ...(center && { lat: String(center.lat), lng: String(center.lng) }) },
      signal,
    })).map(toPlace),
  detail: async (id: string, signal?: AbortSignal) =>
    toPlaceDetail(await http.get<PlaceDetailDto>("/places/" + encodeURIComponent(id), { signal })),
  /** 지도 범위 안의 장소 (일반 지도처럼 주변 장소를 깔아 두는 용도). 많으면 서버가 묶어서 돌려줍니다. */
  inBounds: async (b: LatLngBounds, { zoom, ...filter }: PlaceMapFilter, signal?: AbortSignal): Promise<PlacesInBounds> =>
    toPlacesInBounds(await http.get<PlacesInBoundsDto>("/places", { query: { ...boundsQuery(b, filter), zoom }, signal })),
  /** 지도 범위 안의 장소 목록. 묶지 않습니다 (한 묶음에 든 장소를 보여 주는 용도) */
  listInBounds: async (b: LatLngBounds, filter: PlaceBoundsFilter, signal?: AbortSignal): Promise<MapPlace[]> =>
    toPlacesInBounds(
      await http.get<PlacesInBoundsDto>("/places", { query: { ...boundsQuery(b, filter), cluster: "false" }, signal }),
    ).places,
  /**
   * 지도를 축소했을 때 보여 줄 SYSTEM 대표 장소 (common 5.32). 격자 칸마다 후보를 순서대로 돌려주고, 내가 저장한 장소는 빠집니다.
   * zoom: 칸 크기를 정하는 화면 줌(mapGridZoom)
   */
  representatives: async (
    b: LatLngBounds,
    { category, zoom }: { category: PlaceCategory | null; zoom: number },
    signal?: AbortSignal,
  ): Promise<PlaceCandidate[][]> =>
    toRepresentativeCells(await http.get<RepresentativePlacesDto>("/places/representatives", { query: { ...boundsQuery(b, { category }), zoom }, signal })),
  /** 내 장소를 만들고 내 지도에 저장합니다. 응답의 savedPlaceId는 저장 목록에서도 찾을 수 있어 쓰지 않습니다. */
  createCustom: async (input: CreateCustomPlaceInput) => toPlace(await http.post<PlaceDto & { savedPlaceId?: string }>("/places", input)),
};

/**
 * 주소로 위치 찾기 (#629, common 5.31). 행정안전부 도로명주소 API를 백엔드가 부릅니다.
 * 위치는 건물 기준이라 화면은 지도를 옮기기만 하고, 사용자가 핀을 맞춘 뒤 확정합니다.
 */
export const addressApi = {
  search: async (q: string, signal?: AbortSignal): Promise<AddressSearchResult> =>
    toAddressSearchResult(await http.get<AddressSearchDto>("/addresses/search", { query: { q }, signal })),
  locate: async (id: string): Promise<LatLng> => {
    const { lat, lng } = await http.get<AddressLocationDto>(`/addresses/${encodeURIComponent(id)}/location`);
    return { lat, lng };
  },
};

/** 내 지도 카테고리 칩 설정: 보이는 카테고리를 순서대로 (계정에 저장) */
export const mapCategoryApi = {
  get: async () => (await http.get<{ categories: PlaceCategory[] }>("/me/map-categories")).categories,
  save: async (categories: PlaceCategory[]) =>
    (await http.put<{ categories: PlaceCategory[] }>("/me/map-categories", { categories })).categories,
};

/** 지도 핀 색 설정: 저장 핀은 방문 상태별, 시스템 핀은 카테고리별 팔레트 색 (계정에 저장) */
export const pinColorApi = {
  get: async () => toPinColors(await http.get<PinColorsDto>("/me/pin-colors")),
  /** 보낸 쪽(saved · system)만 바꿉니다. */
  save: async (input: Partial<PinColors>) =>
    toPinColors(await http.put<PinColorsDto>("/me/pin-colors", input satisfies PinColorsUpdateDto)),
};

export const savedPlaceApi = {
  list: async (): Promise<SavedPlace[]> => (await http.get<SavedPlaceDto[]>("/saved-places")).map(toSavedPlace),
  save: (input: SavePlacesInput) => http.post<SaveResult>("/saved-places", input),
  update: async (input: UpdateSavedPlacesInput) =>
    (await http.patch<SavedPlaceDto[]>("/saved-places", input)).map(toSavedPlace),
  remove: (ids: string[]) => http.delete<void>("/saved-places", { ids }),
  /**
   * 내 저장 장소에 사진 붙이기 (#292). mediaId는 purpose SAVED_PLACE로 올리고 확인까지 마친 사진입니다.
   * 지금은 장소당 1장이라 이미 있으면 409 SAVED_PLACE_PHOTO_LIMIT입니다(바꿀 때는 replacePhoto).
   */
  addPhoto: async (savedPlaceId: string, mediaId: number): Promise<SavedPlacePhoto> =>
    toSavedPlacePhoto(
      await http.post<SavedPlacePhotoDto>(`/saved-places/${encodeURIComponent(savedPlaceId)}/photos`, { mediaId }),
    ),
  /** 내 저장 장소의 사진 지우기 (#293). 사진 파일까지 지워집니다. */
  removePhoto: (savedPlaceId: string, photoId: string) =>
    http.delete<void>(`/saved-places/${encodeURIComponent(savedPlaceId)}/photos/${encodeURIComponent(photoId)}`),
  /**
   * 내 저장 장소의 사진을 새 사진으로 바꾸기. 서버가 한 트랜잭션에서 바꾸므로 실패하면 기존 사진이 그대로 남습니다.
   * 사진 id는 그대로이고 url · createdAt이 바뀝니다.
   */
  replacePhoto: async (savedPlaceId: string, photoId: string, mediaId: number): Promise<SavedPlacePhoto> =>
    toSavedPlacePhoto(
      await http.put<SavedPlacePhotoDto>(
        `/saved-places/${encodeURIComponent(savedPlaceId)}/photos/${encodeURIComponent(photoId)}`,
        { mediaId },
      ),
    ),
};
