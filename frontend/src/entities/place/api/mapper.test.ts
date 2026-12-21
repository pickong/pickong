import { describe, expect, it } from "vitest";
import type { SavedPlaceDto } from "./dto";
import { toAddressSearchResult, toPlaceCluster, toPlaceDetail, toSavedPlace } from "./mapper";

describe("toPlaceCluster", () => {
  const dto = { lat: 37.5, lng: 127, count: 3, bounds: { west: 126.9, south: 37.4, east: 127.1, north: 37.6 } };

  it("좌표 · 개수 · 범위를 옮긴다", () => {
    expect(toPlaceCluster(dto)).toMatchObject({
      location: { lat: 37.5, lng: 127 },
      count: 3,
      bounds: { west: 126.9, south: 37.4, east: 127.1, north: 37.6 },
    });
  });

  it("범위가 같으면 id가 같고, 다르면 다르다", () => {
    expect(toPlaceCluster(dto).id).toBe(toPlaceCluster({ ...dto, count: 9 }).id);
    expect(toPlaceCluster(dto).id).not.toBe(toPlaceCluster({ ...dto, bounds: { ...dto.bounds, west: 126 } }).id);
  });
});

describe("toSavedPlace · 내 사진 (#292)", () => {
  const dto: SavedPlaceDto = {
    id: "12",
    place: {
      id: "p-1", name: "장소", address: "주소", region: "성수", lat: 37.5, lng: 127, category: "CAFE",
      isCustom: false, visibility: "PUBLIC", description: "", imageUrl: "https://default.jpg", businessHours: null,
    },
    collectionIds: [],
    visitStatus: "WANT_TO_GO",
    memo: null,
    savedAt: "2026-12-01T00:00:00Z",
    source: { type: "SEARCH", refId: null, label: "직접 저장" },
    photo: { id: "45", url: "https://signed/mine.webp", createdAt: "2026-12-01T01:00:00Z" },
  };

  it("내 사진을 옮기고, 장소 기본 사진은 그대로 둔다", () => {
    const saved = toSavedPlace(dto);
    expect(saved.photo).toEqual({ id: "45", url: "https://signed/mine.webp", createdAt: "2026-12-01T01:00:00Z" });
    expect(saved.place.imageUrl).toBe("https://default.jpg");
  });

  it("사진이 null이거나 빠진 응답(예전 서버)은 photo=null", () => {
    expect(toSavedPlace({ ...dto, photo: null }).photo).toBeNull();
    const withoutPhoto: SavedPlaceDto = { ...dto };
    delete withoutPhoto.photo;
    expect(toSavedPlace(withoutPhoto).photo).toBeNull();
  });

  it("장소 상세의 saved에도 내 사진이 들어간다", () => {
    const detail = toPlaceDetail({
      place: { ...dto.place },
      weeklyHours: [],
      hoursExceptions: [],
      saved: dto,
    });
    expect(detail.saved?.photo?.url).toBe("https://signed/mine.webp");
  });
});

describe("toSavedPlace · 제보 자격", () => {
  const placeId = "56e143a4-d870-43de-ba9e-14c291196334";
  const dto: SavedPlaceDto = {
    id: "7",
    place: {
      id: placeId, name: "장소", address: "주소", region: "성수", lat: 37.5, lng: 127, category: "PARK",
      isCustom: true, visibility: "PRIVATE", description: "장소 설명", imageUrl: null, businessHours: null,
    },
    collectionIds: ["4"], visitStatus: "VISITED", memo: "개인 기록", savedAt: "2026-12-01T00:00:00Z",
    source: { type: "CUSTOM", refId: null, label: "직접 추가" },
  };

  it("true일 때 원본 장소 UUID와 나머지 저장 필드를 함께 보존한다", () => {
    expect(toSavedPlace({ ...dto, canSubmitPlace: true })).toMatchObject({
      id: "7", place: { id: placeId, description: "장소 설명" }, canSubmitPlace: true,
      collectionIds: ["4"], visitStatus: "VISITED", memo: "개인 기록", source: dto.source,
    });
  });

  it.each([false, null, undefined, "true", 1])("서버 값 %s는 제보 불가로 다룬다", (value) => {
    expect(toSavedPlace({ ...dto, canSubmitPlace: value as SavedPlaceDto["canSubmitPlace"] }).canSubmitPlace).toBe(false);
  });

  it("구버전 응답의 누락 필드는 제보 불가로 다룬다", () => {
    expect(toSavedPlace(dto).canSubmitPlace).toBe(false);
  });

  it.each(["PENDING", "APPROVED", "REJECTED"])("제보 상태 %s를 그대로 옮긴다 (#519)", (status) => {
    expect(toSavedPlace({ ...dto, submissionStatus: status }).submissionStatus).toBe(status);
  });

  it("반려 사유는 반려일 때만 앞뒤 공백을 지우고 옮긴다", () => {
    expect(toSavedPlace({ ...dto, submissionStatus: "REJECTED", submissionRejectReason: "  주소가 달라요 " }).submissionRejectReason)
      .toBe("주소가 달라요");
    expect(toSavedPlace({ ...dto, submissionStatus: "REJECTED", submissionRejectReason: "  " }).submissionRejectReason).toBeNull();
    expect(toSavedPlace({ ...dto, submissionStatus: "REJECTED" }).submissionRejectReason).toBeNull();
    expect(toSavedPlace({ ...dto, submissionStatus: "PENDING", submissionRejectReason: "지난 사유" }).submissionRejectReason).toBeNull();
  });

  it.each([undefined, null, "", "pending", "UNKNOWN"])("제보 상태 %s는 제보 이력 없음으로 다룬다", (status) => {
    expect(toSavedPlace({ ...dto, submissionStatus: status }).submissionStatus).toBeNull();
  });
});

describe("toAddressSearchResult", () => {
  it("빈 건물 이름은 null로 바꾸고 전체 개수를 그대로 둔다 (#629)", () => {
    const result = toAddressSearchResult({
      addresses: [
        { id: "a", roadAddress: "서울특별시 성동구 왕십리로 83-21", jibunAddress: "성수동1가 685-700", buildingName: "아크로 서울포레스트", zipCode: "04769" },
        { id: "b", roadAddress: "서울특별시 성동구 서울숲2길 17", jibunAddress: "성수동1가 668-80", buildingName: "", zipCode: "04765" },
      ],
      totalCount: 12,
    });
    expect(result.totalCount).toBe(12);
    expect(result.addresses.map((a) => a.buildingName)).toEqual(["아크로 서울포레스트", null]);
  });
});
