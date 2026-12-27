import type { Visibility } from "@/shared/config/visibility";
import type { HoursException, PlaceCategory, SavedPlaceSourceType, VisitStatus, WeeklyHours } from "../model";

export interface PlaceDto {
  id: string;
  name: string;
  address: string | null;
  region: string | null;
  lat: number;
  lng: number;
  category: PlaceCategory;
  isCustom: boolean;
  visibility: Visibility;
  description: string | null;
  imageUrl: string | null;
  businessHours: { open: string; close: string; closedDays: number[] } | null;
}

export interface PlaceClusterDto {
  lat: number;
  lng: number;
  count: number;
  bounds: { west: number; south: number; east: number; north: number };
}

export interface PlacesInBoundsDto {
  places: (PlaceDto | PublicMapPlaceDto)[];
  clusters: PlaceClusterDto[];
}

export interface PublicMapPlaceDto extends Pick<PlaceDto, "id" | "name" | "address" | "lat" | "lng"> {
  category: string | null;
  sourceType: string;
}

/** GET /places/representatives (common 5.32). 모두 SYSTEM 장소라 sourceType이 없습니다 */
export interface RepresentativePlacesDto {
  cells: { places: (Omit<PublicMapPlaceDto, "sourceType"> & { tier: number })[] }[];
}

export interface SavedPlaceDto {
  id: string;
  place: PlaceDto;
  collectionIds: string[];
  visitStatus: VisitStatus;
  memo: string | null;
  savedAt: string;
  source: { type: SavedPlaceSourceType; refId: string | null; label: string };
  /** 내가 올린 사진 (#292). 백엔드 · mock 모두 내려주지만, 예전 응답과 맞추려고 없을 수도 있게 둡니다. */
  photo?: SavedPlacePhotoDto | null;
  canSubmitPlace?: boolean | null;
  /** 가장 최근 제보의 상태. 목록에만 있고 제보한 적이 없으면 생략됩니다 (#519) */
  submissionStatus?: string | null;
  /** 가장 최근 제보가 반려면 그 사유. 아니면 생략됩니다 (#519) */
  submissionRejectReason?: string | null;
  /** 남이 공유한 내 장소를 가져와 만든 복제본이면 원본 장소 id (#509) */
  copiedFromPlaceId?: string | null;
}

/** POST /saved-places/{savedPlaceId}/photos 응답 · 저장 장소 응답의 photo */
export interface SavedPlacePhotoDto {
  id: string;
  url: string;
  createdAt: string;
}

export interface PlaceDetailDto {
  place: Omit<PlaceDto, "category" | "region" | "description" | "businessHours"> &
    Partial<Pick<PlaceDto, "region" | "description" | "businessHours">> & { category: string | null };
  weeklyHours: WeeklyHours[];
  hoursExceptions: HoursException[];
  hasPersonalRecords?: boolean;
  saved: SavedPlaceDto | null;
  discoveredFrom?: { postId: string; authorUsername: string; quote: string; imageUrl: string | null } | null;
  relatedPostCount?: number;
  visits?: { planId: string; title: string; date: string }[];
  isOwner?: boolean;
}

/**
 * GET/PUT /me/pin-colors.
 * saved: 방문 상태 → 저장 핀 팔레트 키, system: 카테고리 → 카테고리 핀 팔레트 키.
 * PUT은 보낸 쪽(saved · system)만 바꾸고, 응답은 늘 둘 다 돌려줍니다.
 */
export interface PinColorsDto {
  saved: Partial<Record<VisitStatus, string>>;
  system?: Partial<Record<string, string>>;
}

export type PinColorsUpdateDto = Partial<{
  saved: Record<VisitStatus, string>;
  system: Record<PlaceCategory, string>;
}>;

/** GET /addresses/search (#629, common 5.31) */
export interface AddressSearchDto {
  addresses: { id: string; roadAddress: string; jibunAddress: string; buildingName: string | null; zipCode: string }[];
  totalCount: number;
}

/** GET /addresses/{addressId}/location. 건물 기준 WGS84 */
export interface AddressLocationDto {
  lat: number;
  lng: number;
}
