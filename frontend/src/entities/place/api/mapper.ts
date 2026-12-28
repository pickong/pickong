import type { AddressSearchResult, MapPlace, Place, PlaceCluster, PlaceCandidate, PlaceDetail, PlacesInBounds, SavedPlace, SavedPlacePhoto, SavedPlaceSubmissionStatus } from "../model";
import { normalizeSavedPinColors, normalizeSystemPinColors, type PinColors } from "../pinColors";
import type { AddressSearchDto, PinColorsDto, PlaceClusterDto, PlaceDetailDto, PlaceDto, PlacesInBoundsDto, PublicMapPlaceDto, RepresentativePlacesDto, SavedPlaceDto, SavedPlacePhotoDto } from "./dto";

export const toPlace = (dto: PlaceDto): Place => ({
  id: dto.id,
  name: dto.name,
  address: dto.address ?? "",
  region: dto.region ?? "",
  location: { lat: dto.lat, lng: dto.lng },
  category: dto.category,
  isCustom: dto.isCustom,
  visibility: dto.visibility,
  description: dto.description ?? "",
  imageUrl: dto.imageUrl,
  businessHours: dto.businessHours,
});

export const toPlaceCluster = ({ lat, lng, count, bounds }: PlaceClusterDto): PlaceCluster => ({
  id: [bounds.west, bounds.south, bounds.east, bounds.north].join(","),
  location: { lat, lng },
  count,
  bounds,
});

function toMapPlace(dto: PlaceDto | PublicMapPlaceDto): MapPlace {
  if (!("sourceType" in dto)) return toPlace(dto);
  return { publicSummary: true, id: dto.id, name: dto.name, address: dto.address,
    location: { lat: dto.lat, lng: dto.lng }, category: dto.category, sourceType: dto.sourceType };
}

export const toPlacesInBounds = (dto: PlacesInBoundsDto): PlacesInBounds => ({
  places: dto.places.map(toMapPlace),
  clusters: dto.clusters.map(toPlaceCluster),
});

export const toRepresentativeCells = (dto: RepresentativePlacesDto): PlaceCandidate[][] =>
  dto.cells.map(({ places }) =>
    places.map(({ tier, ...place }) => ({ place: toMapPlace({ ...place, sourceType: "SYSTEM" }), tier })));

export const toSavedPlace = (dto: SavedPlaceDto): SavedPlace => ({
  id: dto.id,
  place: toPlace(dto.place),
  collectionIds: dto.collectionIds,
  visitStatus: dto.visitStatus,
  memo: dto.memo ?? "",
  savedAt: dto.savedAt,
  source: dto.source,
  photo: dto.photo ? toSavedPlacePhoto(dto.photo) : null,
  canSubmitPlace: dto.canSubmitPlace === true,
  submissionStatus: toSubmissionStatus(dto.submissionStatus),
  // 반려가 아닌데 사유가 오거나 빈 문자열이면 보여 주지 않습니다
  submissionRejectReason: toSubmissionStatus(dto.submissionStatus) === "REJECTED" ? dto.submissionRejectReason?.trim() || null : null,
  copiedFromPlaceId: dto.copiedFromPlaceId ?? null,
});

const SUBMISSION_STATUSES: readonly SavedPlaceSubmissionStatus[] = ["PENDING", "APPROVED", "REJECTED"];

/** 모르는 값은 제보 이력이 없는 것으로 다룹니다 */
const toSubmissionStatus = (value: string | null | undefined): SavedPlaceSubmissionStatus | null =>
  SUBMISSION_STATUSES.find((status) => status === value) ?? null;

export const toSavedPlacePhoto = ({ id, url, createdAt }: SavedPlacePhotoDto): SavedPlacePhoto => ({ id, url, createdAt });

export const toPlaceDetail = (dto: PlaceDetailDto): PlaceDetail => ({
  place: {
    ...dto.place,
    address: dto.place.address ?? "",
    region: dto.place.region ?? "",
    description: dto.place.description ?? "",
    businessHours: dto.place.businessHours ?? null,
    location: { lat: dto.place.lat, lng: dto.place.lng },
  },
  weeklyHours: dto.weeklyHours,
  hoursExceptions: dto.hoursExceptions,
  hasPersonalRecords: dto.hasPersonalRecords ?? false,
  saved: dto.saved ? toSavedPlace(dto.saved) : null,
  discoveredFrom: dto.discoveredFrom ?? null,
  relatedPostCount: dto.relatedPostCount ?? null,
  visits: dto.visits ?? null,
  isOwner: dto.isOwner ?? false,
});

/** 핀 색 설정. 모르는 색이나 빠진 값은 기본 색으로 바꿉니다. */
export const toPinColors = (dto: PinColorsDto): PinColors => ({
  saved: normalizeSavedPinColors(dto.saved),
  system: normalizeSystemPinColors(dto.system),
});

export const toAddressSearchResult = (dto: AddressSearchDto): AddressSearchResult => ({
  addresses: dto.addresses.map(({ id, roadAddress, jibunAddress, buildingName, zipCode }) => ({
    id,
    roadAddress,
    jibunAddress,
    buildingName: buildingName || null,
    zipCode,
  })),
  totalCount: dto.totalCount,
});
