import type { Visibility } from "@/shared/config/visibility";
import type { LatLng, LatLngBounds } from "@/shared/lib/geo";

export type PlaceCategory =
  | "CAFE"
  | "RESTAURANT"
  | "PHOTO_SPOT"
  | "SHOP"
  | "EXHIBITION"
  | "STREET"
  | "PARK"
  | "ATTRACTION"
  | "STATION"
  | "ETC";

export interface BusinessHours {
  open: string; // HH:mm
  close: string; // HH:mm (24:00 = 자정)
  closedDays: number[]; // 0=일 ~ 6=토
}

export interface Place {
  id: string;
  name: string;
  address: string;
  region: string;
  location: LatLng;
  category: PlaceCategory;
  /** 사용자가 지도에서 좌표를 직접 지정한 장소 */
  isCustom: boolean;
  visibility: Visibility;
  description: string;
  imageUrl: string | null;
  /** 없으면 "영업시간 확인 필요" */
  businessHours: BusinessHours | null;
}

/** 지도에서 하나로 묶은 장소들 */
export interface PlaceCluster {
  id: string;
  /** 묶인 장소들의 평균 위치 */
  location: LatLng;
  count: number;
  /** 묶인 장소들을 모두 포함하는 범위 */
  bounds: LatLngBounds;
}

/** 지도 범위 조회 결과: 혼자 있는 장소와 묶음 */
export interface PlacesInBounds {
  places: MapPlace[];
  clusters: PlaceCluster[];
}

/** 지도 한 칸에 보여 줄 장소 후보. 칸 안에서는 먼저 보여 줄 순서대로입니다 */
export interface PlaceCandidate {
  place: MapPlace;
  /** 서비스가 정한 중요도 등급. 작을수록 먼저. 인기 순위가 아닙니다 */
  tier: number;
}

/** 지도에 그릴 SYSTEM 장소: 칸마다 후보를 담고, 화면이 칸마다 한 곳을 그립니다 */
export interface SystemPlaces {
  /** 칸마다 대표 후보를 받았는지. false면 모든 장소이고 한 칸에 한 곳씩입니다 */
  representative: boolean;
  cells: PlaceCandidate[][];
}

/** 공개 지도 GET은 회원별 저장·방문이나 상세 정보를 제공하지 않습니다. */
export interface PublicMapPlace {
  publicSummary: true;
  id: string;
  name: string;
  address: string | null;
  location: LatLng;
  category: string | null;
  sourceType: string;
}

export type PlaceDetailPlace = Omit<Place, "category"> & { category: string | null };
export type WeeklyHours = { dayOfWeek: number; openTime: number; closeTime: number; closed: boolean };
export type HoursException = { exceptionDate: string; openTime: number | null; closeTime: number | null; closed: boolean; note: string | null };

export type MapPlace = Place | PublicMapPlace;

export function isPublicMapPlace(place: MapPlace): place is PublicMapPlace {
  return "publicSummary" in place;
}

export type VisitStatus = "WANT_TO_GO" | "VISITED";

/** 내 장소를 공개 지도에 올린 제보의 심사 상태 (#519). 제보 엔티티의 상태와 같은 값입니다 */
export type SavedPlaceSubmissionStatus = "PENDING" | "APPROVED" | "REJECTED";

export type SavedPlaceSourceType = "POST" | "COLLECTION" | "LINK_IMPORT" | "SEARCH" | "CUSTOM";

/** 저장한 장소에 내가 올린 사진 (#292). 장소 기본 사진(place.imageUrl)과 별개입니다. */
export interface SavedPlacePhoto {
  id: string;
  /** 서명된 주소라 몇십 분 뒤 만료됩니다. 저장해 두지 말고 저장 장소 응답에서 새로 받습니다. */
  url: string;
  createdAt: string;
}

export interface SavedPlace {
  id: string;
  place: Place;
  collectionIds: string[];
  visitStatus: VisitStatus;
  memo: string;
  savedAt: string;
  source: { type: SavedPlaceSourceType; refId: string | null; label: string };
  /** 내가 올린 사진. 없으면 null. 지금은 장소당 1장입니다 (여러 장으로 늘리면 목록으로 바꿈) */
  photo: SavedPlacePhoto | null;
  canSubmitPlace: boolean;
  /** 이 장소를 원본으로 한 가장 최근 제보의 상태. 제보한 적이 없거나 목록이 아닌 응답이면 null (#519) */
  submissionStatus: SavedPlaceSubmissionStatus | null;
  /** 가장 최근 제보가 반려면 관리자가 남긴 사유, 아니면 null (#519) */
  submissionRejectReason: string | null;
  /** 남이 공유한 내 장소를 가져와 만든 내 복제본이면 원본 장소 id (#509). 원래 게시물의 장소도 "저장됨"으로 보는 데 씁니다 */
  copiedFromPlaceId: string | null;
}

export interface PlaceDetail {
  place: PlaceDetailPlace;
  weeklyHours: WeeklyHours[];
  hoursExceptions: HoursException[];
  hasPersonalRecords: boolean;
  saved: SavedPlace | null;
  discoveredFrom: { postId: string; authorUsername: string; quote: string; imageUrl: string | null } | null;
  relatedPostCount: number | null;
  visits: { planId: string; title: string; date: string }[] | null;
  /** 내가 직접 등록한 장소라 수정 · 삭제할 수 있는지 */
  isOwner: boolean;
}

export interface SaveResult {
  /** 새로 저장한 장소 */
  createdPlaceIds: string[];
  /** 이미 저장되어 있어 컬렉션에만 연결한 장소 */
  linkedPlaceIds: string[];
}

/** 주소 검색 결과 한 건 (#629, common 5.31). id는 위치를 받을 때 그대로 넘기고 해석하지 않습니다. */
export interface AddressMatch {
  id: string;
  roadAddress: string;
  jibunAddress: string;
  buildingName: string | null;
  zipCode: string;
}

export interface AddressSearchResult {
  addresses: AddressMatch[];
  /** 검색어에 맞는 전체 주소 수. addresses보다 많으면 더 자세히 입력하라고 안내합니다 */
  totalCount: number;
}
