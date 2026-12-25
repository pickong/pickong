import { randomUUID } from "node:crypto";
import {
  byCollectionOrder,
  canView,
  canReadCollection,
  canSellCollections,
  pauseIneligibleSales,
  publicCollectionPlaceIds,
  activePurchase,
  collectionCommerce,
  collectionDto,
  collectionMemberActive,
  collectionPlaceIds,
  db,
  distanceMeters,
  findPlace,
  findUser,
  isBlocking,
  isLockedCollection,
  ME_ID,
  nextCollectionOrder,
  nextId,
  placeDto,
  savedPlaceDto,
} from "../db.ts";
import type { CollectionRow, PlaceRow, SavedPlaceRow } from "../fixtures/types.ts";
import { PLACE_CATEGORIES } from "../lib/placeCategories.ts";
import { currentUserId, requireUser } from "./auth.ts";
import { canSubmitPlace, latestSubmission } from "./placeSubmissions.ts";
import { deleteSavedPlaceMedia, ensureSavedPlacePhoto } from "./media.ts";
import { clusterPlaces, inBounds, listPlaces, MAX_ZOOM, MIN_ZOOM, representativeCells } from "../lib/placeMap.ts";
import { isSingleInitialConsonant, PLACE_SEARCH_LIMIT, searchPlaces } from "../lib/placeSearch.ts";
import { rejectCollectionPurchase } from "../lib/collectionPurchase.ts";
import { HttpError, notFound, RawResponse, type Route } from "../router.ts";

/**
 * 내가 볼 수 있는 게시물에 올라간 장소인지 (#312, 백엔드 SourceVisibilitySql.placeOnReadableFeed와 같은 기준).
 * 내 장소는 기본 비공개지만 게시물에 올리면 그 게시물의 공개 범위를 따릅니다. 차단 사이(양방향)면 작성자 본인 글이 아닌 한 못 봅니다.
 */
const onReadablePost = (placeId: string) =>
  db.posts.some(
    (post) =>
      post.photos.some((ph) => ph.placeId === placeId)
      && (post.authorId === ME_ID
        || (!isBlocking(ME_ID, post.authorId) && !isBlocking(post.authorId, ME_ID) && canView(post.authorId, post.visibility))),
  );

/** 상세 · 저장 대상: 공개 장소, 내가 만든 장소, 또는 내가 볼 수 있는 게시물에 올라간 장소 */
const placeOr404 = (id: string, viewerId = ME_ID) => {
  const place = findPlace(id);
  if (!place || !(canView(place.ownerId ?? "", place.visibility, viewerId) || (viewerId === ME_ID && onReadablePost(place.id)))) return notFound("장소");
  return place;
};

function weeklyHours(hours: { open: string; close: string; closedDays: number[] } | null) {
  if (!hours) return [];
  const minutes = (value: string) => {
    const [hour, minute] = value.split(":").map(Number);
    return hour * 60 + minute;
  };
  const openTime = minutes(hours.open);
  const close = minutes(hours.close);
  const closeTime = close <= openTime ? close + 1440 : close;
  return Array.from({ length: 7 }, (_, dayOfWeek) => hours.closedDays.includes(dayOfWeek)
    ? { dayOfWeek, openTime: 0, closeTime: 0, closed: true }
    : { dayOfWeek, openTime, closeTime, closed: false });
}

const mySaved = (ownerId = ME_ID) => db.savedPlaces.filter((s) => s.ownerId === ownerId);

/** 그 장소를 저장한 기록. 남의 장소를 가져와 만든 복제본은 원본 id로도 찾습니다 (#509, 백엔드 findByUserIdAndPlace와 같음) */
const mySavedOf = (placeId: string, ownerId = ME_ID) =>
  mySaved(ownerId).find((s) => s.placeId === placeId)
  ?? mySaved(ownerId).find((s) => findPlace(s.placeId)?.copiedFromPlaceId === placeId);

/**
 * 남의 내 장소(CUSTOM)를 가져오면 내 소유의 비공개 복제본을 저장합니다 (#509, 백엔드 CustomPlaceUseCase.copyFor와 같음).
 * 같은 원본에서 만든 살아 있는 복제본이 있으면 그것을 씁니다. SYSTEM 장소와 내 장소는 그대로입니다.
 */
function placeToSave(place: PlaceRow, userId: string): string {
  if (!place.isCustom || place.ownerId === userId) return place.id;
  const existing = db.places.find((p) => p.ownerId === userId && p.copiedFromPlaceId === place.id);
  if (existing) return existing.id;
  const copy: PlaceRow = {
    id: randomUUID(),
    name: place.name,
    address: place.address,
    region: place.region,
    lat: place.lat,
    lng: place.lng,
    category: place.category,
    isCustom: true,
    ownerId: userId,
    visibility: "PRIVATE",
    description: place.description,
    imageUrl: null,
    businessHours: null,
    copiedFromPlaceId: place.id,
  };
  db.places.push(copy);
  return copy.id;
}

/** 백엔드처럼 새로 만든 것은 201 */
const json201 = (data: unknown) =>
  new RawResponse(201, { "Content-Type": "application/json; charset=utf-8" }, JSON.stringify(data));

const collectionOr404 = (id: string, viewerId: string | null) => {
  const c = db.collections.find((col) => col.id === id);
  if (!c || !canReadCollection(c, viewerId)) {
    throw new HttpError(404, "COLLECTION_NOT_FOUND", "컬렉션을 찾을 수 없어요.");
  }
  return c;
};

/** 유료 컬렉션 미리보기로 보여 줄 장소 수 */
const PREVIEW_COUNT = 2;
const PRICE_MIN = 500;
const PRICE_MAX = 50000;
/** 백엔드 Collection.MAX_TITLE_LENGTH · MAX_DESCRIPTION_LENGTH와 같음 (글자 = 코드 포인트) */
const COLLECTION_TITLE_MAX = 30;
const COLLECTION_DESCRIPTION_MAX = 200;
const VISIBILITIES: unknown[] = ["PUBLIC", "FOLLOWERS", "PRIVATE"];
/** 백엔드 PinColor와 같은 값. 정하지 않으면 GREEN (ERD 기본값) */
const PIN_COLORS: unknown[] = ["LIME", "GREEN", "BROWN"];

/** 내 컬렉션 목록: 백엔드처럼 공개 범위와 관계없이 내가 정한 순서 (관리자 숨김은 뺌) */
const myCollectionList = (userId: string) =>
  db.collections
    .filter((c) => c.ownerId === userId && !c.hiddenAt)
    .sort(byCollectionOrder)
    .map((c) => collectionDto(c, userId));

function parsePrice(raw: unknown): number | null {
  if (raw === undefined || raw === null) return null;
  if (typeof raw !== "number" || !Number.isInteger(raw) || raw < PRICE_MIN || raw > PRICE_MAX || raw % 100 !== 0) {
    throw new HttpError(400, "INVALID_COLLECTION_PRICE", "가격은 500원부터 50,000원까지 100원 단위로 입력해 주세요.");
  }
  return raw;
}

function requirePublicPrice(price: number | null, visibility: string) {
  if (price !== null && visibility !== "PUBLIC") {
    throw new HttpError(400, "PAID_COLLECTION_REQUIRES_PUBLIC", "유료 컬렉션은 전체 공개만 가능해요.");
  }
}

function requireSeller(userId: string) {
  if (!canSellCollections(userId)) throw new HttpError(403, "CREATOR_SELLING_NOT_ALLOWED", "활동 중인 승인 크리에이터만 판매할 수 있어요.");
}

function invalidSaleStatus(): never {
  throw new HttpError(400, "INVALID_COLLECTION_SALE_STATUS", "판매 상태를 확인해 주세요.");
}

/** 1~5 정수만 받습니다. 4.0은 되고 4.5는 안 됩니다. */
function parseRating(raw: unknown): number {
  if (typeof raw !== "number" || !Number.isInteger(raw) || raw < 1 || raw > 5) {
    throw new HttpError(400, "INVALID_RATING", "별점은 1점부터 5점까지 정수로 입력해 주세요.");
  }
  return raw;
}

/** 한 번에 담을 수 있는 장소 수 (백엔드 CollectionCommandService.MAX_PLACES_PER_ADD와 같음) */
const MAX_PLACES_PER_ADD = 100;

/** 문자열 목록에서 중복을 뺀 것 (처음 나온 순서 유지). 목록이 아니면 빈 목록 */
const distinctStrings = (value: unknown): string[] =>
  Array.isArray(value) ? [...new Set(value.filter((v): v is string => typeof v === "string"))] : [];

const myCollectionOr404 = (id: string, viewerId: string, editable = true) => {
  const c = collectionOr404(id, viewerId);
  if (c.ownerId !== viewerId) throw new HttpError(403, "COLLECTION_NOT_OWNER", "내 컬렉션만 수정 · 삭제할 수 있어요.");
  if (editable && c.hiddenAt) throw new HttpError(400, "COLLECTION_HIDDEN", "숨김 처리된 컬렉션은 수정할 수 없어요.");
  return c;
};

/**
 * 저장 API(POST · PATCH /saved-places)의 컬렉션 필드. 백엔드처럼 값이 있으면 거절합니다 (#548).
 * 컬렉션 담기는 POST /collections/{id}/items로 합니다. 빈 목록은 받습니다.
 */
const rejectCollectionLink = (...lists: unknown[]) => {
  if (lists.some((ids) => Array.isArray(ids) && ids.length > 0)) {
    throw new HttpError(400, "COLLECTION_LINK_NOT_SUPPORTED", "컬렉션에 담기는 아직 지원하지 않아요.");
  }
};


/** 저장 목록 · 장소 상세의 저장 기록에 붙이는 제보 정보 (#519, #524). 백엔드처럼 제보한 적이 없거나 반려가 아니면 해당 필드를 넣지 않습니다 */
function submissionFields(place: PlaceRow | undefined, userId: string | null) {
  const submission = latestSubmission(place, userId);
  return {
    canSubmitPlace: canSubmitPlace(place, userId),
    ...(submission && { submissionStatus: submission.status }),
    ...(submission?.rejectReason && { submissionRejectReason: submission.rejectReason }),
  };
}

export const placeRoutes: Route[] = [
  {
    /**
     * 지도 범위 안의 장소 (일반 지도처럼 주변 장소 표시용). bbox=서,남,동,북 · category(선택)
     * 좌표가 많으면 백엔드처럼 격자로 묶어 clusters로 돌려줍니다 (mocks/lib/placeMap.ts).
     * cluster=false면 묶지 않은 목록(이름순 최대 500곳)을 places로만 돌려줍니다.
     * zoom(11~21 정수)을 보내면 묶는 칸 크기를 범위 대신 줌으로 정하고, 범위에 걸친 칸은 전체를 셉니다.
     * excludeSaved=true면 로그인한 회원이 저장한 장소를 뺍니다 (묶음 개수에서도).
     * system=true면 출처가 SYSTEM인 장소만, false면 SYSTEM이 아닌 장소만 (mock에서는 직접 등록하지 않은 장소를 SYSTEM으로 봅니다).
     */
    method: "GET",
    path: "/api/v1/places",
    handler: (ctx) => {
      const { query } = ctx;
      const [west, south, east, north] = (query.get("bbox") ?? "").split(",").map(Number);
      if ([west, south, east, north].some((n) => !Number.isFinite(n))) throw new HttpError(400, "BAD_BBOX", "지도 범위를 확인해 주세요.");
      if (south > north || west > east) throw new HttpError(400, "BAD_BBOX", "지도 범위를 확인해 주세요.");
      const bounds = { west, south, east, north };
      const zoom = query.has("zoom") ? Number(query.get("zoom")) : null;
      if (zoom !== null && !(Number.isInteger(zoom) && zoom >= MIN_ZOOM && zoom <= MAX_ZOOM)) {
        throw new HttpError(400, "INVALID_INPUT", "지도 줌을 확인해 주세요.");
      }
      const category = query.get("category");
      const system = query.get("system");
      const mine = new Set(query.get("excludeSaved") === "true" ? mySaved(currentUserId(ctx) ?? ME_ID).map((s) => s.placeId) : []);
      const matching = db.places
        .filter((p) => !category || p.category === category)
        .filter((p) => system === null || (system === "true") === !p.isCustom)
        .filter((p) => p.visibility === "PUBLIC")
        .filter((p) => !mine.has(p.id));
      if (query.get("cluster") === "false") return { places: listPlaces(matching.filter((p) => inBounds(p, bounds))).map(placeDto), clusters: [] };
      const { places, clusters } = clusterPlaces(matching, bounds, zoom);
      return { places: places.map(placeDto), clusters };
    },
  },
  {
    /**
     * 지도 대표 장소 (common 5.32): 격자 칸마다 SYSTEM 장소 후보. bbox · zoom(11~21 정수)은 필수, category는 선택.
     * 로그인한 회원이 저장한 장소는 뺍니다. /places/:id보다 먼저 등록해야 합니다.
     */
    method: "GET",
    path: "/api/v1/places/representatives",
    handler: (ctx) => {
      const { query } = ctx;
      const [west, south, east, north] = (query.get("bbox") ?? "").split(",").map(Number);
      const zoom = Number(query.get("zoom") ?? NaN);
      if (![west, south, east, north].every(Number.isFinite) || south > north || west > east
        || !(Number.isInteger(zoom) && zoom >= MIN_ZOOM && zoom <= MAX_ZOOM)) {
        throw new HttpError(400, "INVALID_INPUT", "지도 범위와 줌을 확인해 주세요.");
      }
      const category = query.get("category");
      const mine = new Set(mySaved(currentUserId(ctx) ?? ME_ID).map((s) => s.placeId));
      const places = db.places
        .filter((p) => p.visibility === "PUBLIC" && !p.isCustom && !mine.has(p.id) && (!category || p.category === category));
      return {
        cells: representativeCells(places, { west, south, east, north }, zoom).map((cell) => ({
          places: cell.map(({ id, name, address, lat, lng, category, tier }) => ({ id, name, address, lat, lng, category, tier })),
        })),
      };
    },
  },
  {
    method: "GET",
    path: "/api/v1/places/search",
    delay: 250,
    handler: ({ query }) => {
      const q = (query.get("q") ?? "").trim().replace(/\s+/g, "");
      // 지도 중심(lat · lng)이 있으면 가까운 곳 먼저 (백엔드와 같음, #521)
      const lat = Number(query.get("lat") ?? NaN);
      const lng = Number(query.get("lng") ?? NaN);
      const center = query.has("lat") && query.has("lng") && Number.isFinite(lat) && Number.isFinite(lng) ? { lat, lng } : null;
      // 비었거나 자음 한 글자(ㅂ)면 검색하지 않음 (백엔드와 같음, #432)
      if (!q || isSingleInitialConsonant(q)) return [];
      const candidates = db.places
        .filter((p) => p.category !== "STATION" || q.includes("역"))
        .filter((p) => canView(p.ownerId ?? "", p.visibility));
      return searchPlaces(candidates, q, PLACE_SEARCH_LIMIT, center ? (p) => distanceMeters(p, center) : undefined).map(placeDto);
    },
  },
  {
    method: "GET",
    path: "/api/v1/places/:id",
    handler: (ctx) => {
      const place = placeOr404(ctx.params.id);
      const userId = currentUserId(ctx);
      // 저장 목록과 같이 로그인한 회원의 저장 기록을 봅니다(로그인 없으면 기본 회원)
      const saved = mySavedOf(place.id, userId ?? ME_ID) ?? null;
      const sourcePost =
        (saved?.source.refId && db.posts.find((p) => p.id === saved.source.refId)) ||
        db.posts.find((p) => p.visibility === "PUBLIC" && p.photos.some((ph) => ph.placeId === place.id));
      const author = sourcePost ? findUser(sourcePost.authorId) : null;
      const visits = db.plans
        .filter((p) => p.ownerId === ME_ID && p.items.some((i) => i.placeId === place.id && i.visited))
        .map((p) => ({ planId: p.id, title: p.title, date: p.date }));
      return {
        place: placeDto(place),
        weeklyHours: weeklyHours(place.businessHours ?? null),
        hoursExceptions: [],
        hasPersonalRecords: true,
        // 저장 목록과 같은 제보 정보를 저장 기록에 붙입니다 (#524)
        saved: saved ? { ...savedPlaceDto(saved), ...submissionFields(place, userId) } : null,
        discoveredFrom:
          sourcePost && author
            ? {
                postId: sourcePost.id,
                authorUsername: author.username,
                quote: sourcePost.content.split("\n")[0],
                imageUrl: sourcePost.photos.find((ph) => ph.placeId === place.id)?.url ?? null,
              }
            : null,
        relatedPostCount: db.posts.filter((p) => p.photos.some((ph) => ph.placeId === place.id)).length,
        visits,
        isOwner: place.isCustom && place.ownerId === ME_ID,
      };
    },
  },
  {
    /**
     * 내 장소 만들기 (#312, 백엔드 MyPlaceController와 같은 계약). 지도에서 지정한 위치에 내 장소를 만들고 내 지도에 저장합니다.
     * 내 장소는 항상 비공개이고(visibility · imageUrl은 받지 않음), 응답은 PlaceDto + savedPlaceId입니다.
     */
    method: "POST",
    path: "/api/v1/places",
    delay: 400,
    handler: ({ body }) => {
      const name = String(body?.name ?? "").trim();
      if (!name) throw new HttpError(400, "SUBMISSION_NAME_REQUIRED", "장소 이름을 입력해 주세요.");
      if ([...name].length > 40) throw new HttpError(400, "NAME_TOO_LONG", "장소 이름은 40자까지 쓸 수 있어요.");
      const category = typeof body?.category === "string" ? body.category.trim() : "";
      if (!category) throw new HttpError(400, "CATEGORY_REQUIRED", "카테고리를 선택해 주세요.");
      if (!PLACE_CATEGORIES.some((value) => value === category)) throw new HttpError(400, "INVALID_CATEGORY", "카테고리를 다시 선택해 주세요.");
      const description = String(body?.description ?? "").trim();
      if ([...description].length > 200) throw new HttpError(400, "DESCRIPTION_TOO_LONG", "설명은 200자까지 쓸 수 있어요.");
      const { lat, lng } = body ?? {};
      if (typeof lat !== "number" || typeof lng !== "number" || !Number.isFinite(lat) || !Number.isFinite(lng)
          || lat < -90 || lat > 90 || lng < -180 || lng > 180) {
        throw new HttpError(400, "INVALID_COORDINATES", "위치를 지정해 주세요.");
      }
      const nearest = [...db.places]
        .filter((p) => !p.isCustom)
        .sort((a, b) => distanceMeters(a, body) - distanceMeters(b, body))[0];
      const place = {
        id: randomUUID(),
        name,
        address: `${nearest?.region ?? "선택한 위치"} 부근 · 직접 지정한 좌표`,
        region: nearest?.region ?? "",
        lat: body.lat,
        lng: body.lng,
        category,
        isCustom: true,
        ownerId: ME_ID,
        // 내 장소는 항상 비공개 (공개 지도에 올리는 길은 제보)
        visibility: "PRIVATE" as const,
        description,
        imageUrl: null,
        businessHours: null,
      };
      db.places.push(place);
      const saved: SavedPlaceRow = {
        id: nextId("sp"),
        ownerId: ME_ID,
        placeId: place.id,
        collectionIds: [],
        visitStatus: "WANT_TO_GO",
        memo: "",
        savedAt: new Date().toISOString(),
        source: { type: "CUSTOM", refId: null, label: "직접 등록한 장소" },
      };
      db.savedPlaces.push(saved);
      return json201({ ...placeDto(place), savedPlaceId: saved.id });
    },
  },

  // ── 저장한 장소 (내 지도) ──────────────────────────────
  {
    method: "GET",
    path: "/api/v1/saved-places",
    delay: 250,
    handler: (ctx) => {
      const userId = currentUserId(ctx);
      return mySaved(userId ?? ME_ID)
        .filter((saved) => findPlace(saved.placeId))
        .sort((a, b) => b.savedAt.localeCompare(a.savedAt))
        .map((saved) => ({ ...savedPlaceDto(saved), ...submissionFields(findPlace(saved.placeId), userId) }));
    },
  },
  {
    /**
     * 장소 찜콩. 같은 장소는 한 번만 저장하고(중복 제거), 이미 저장된 장소는 새로 만들지 않고 linkedPlaceIds로 알려 줍니다.
     * 컬렉션 담기는 저장 뒤 POST /collections/{id}/items로 합니다(백엔드와 같이 collectionIds에 값이 있으면 400, #548).
     */
    method: "POST",
    path: "/api/v1/saved-places",
    delay: 400,
    handler: (ctx) => {
      const userId = currentUserId(ctx) ?? ME_ID;
      const { body } = ctx;
      const placeIds: string[] = [...new Set<string>(body?.placeIds ?? [])];
      rejectCollectionLink(body?.collectionIds);
      if (placeIds.length === 0) throw new HttpError(400, "NO_PLACE", "저장할 장소를 선택해 주세요.");

      const created: string[] = [];
      const linked: string[] = [];
      // 하나라도 볼 수 없으면 아무것도 저장하지 않습니다 (백엔드와 같음)
      const places = placeIds.map((placeId) => placeOr404(placeId, userId));
      for (const place of places) {
        const placeId = place.id;
        // 응답은 요청한 원본 id 기준, 저장은 복제본(남의 내 장소일 때)
        const target = placeToSave(place, userId);
        const existing = mySaved(userId).find((s) => s.placeId === target);
        if (existing) {
          linked.push(placeId);
        } else {
          const row: SavedPlaceRow = {
            id: nextId("sp"),
            ownerId: userId,
            placeId: target,
            collectionIds: [],
            visitStatus: "WANT_TO_GO",
            memo: "",
            savedAt: new Date().toISOString(),
            source: body?.source ?? { type: "SEARCH", refId: null, label: "직접 저장" },
          };
          db.savedPlaces.push(row);
          created.push(placeId);
        }
      }
      return { createdPlaceIds: created, linkedPlaceIds: linked };
    },
  },
  {
    method: "PATCH",
    path: "/api/v1/saved-places",
    handler: (ctx) => {
      const userId = currentUserId(ctx) ?? ME_ID;
      const { body } = ctx;
      const ids: string[] = body?.ids ?? [];
      const targets = mySaved(userId).filter((s) => ids.includes(s.id));
      rejectCollectionLink(body?.addCollectionIds, body?.setCollectionIds, body?.removeCollectionIds);
      for (const s of targets) {
        if (body.visitStatus) s.visitStatus = body.visitStatus;
        if (typeof body.memo === "string") s.memo = body.memo;
      }
      pauseIneligibleSales(userId);
      return targets.map(savedPlaceDto);
    },
  },
  {
    method: "DELETE",
    path: "/api/v1/saved-places",
    handler: (ctx) => {
      const userId = currentUserId(ctx) ?? ME_ID;
      const ids: string[] = ctx.body?.ids ?? [];
      // 백엔드처럼 사진 연결만 함께 사라지고 사진 기록은 남습니다 (정리 스케줄러 #307)
      db.savedPlaces = db.savedPlaces.filter((s) => !(s.ownerId === userId && ids.includes(s.id)));
      pauseIneligibleSales(userId);
      return undefined;
    },
  },

  // ── 저장 장소 사진 (#292 · #293, 백엔드와 같은 계약 · 오류 코드) ─────────
  {
    /** 내 저장 장소에 사진 붙이기. 지금은 장소당 1장 */
    method: "POST",
    path: "/api/v1/saved-places/:id/photos",
    delay: 300,
    handler: ({ params, body }) => {
      const saved = mySaved().find((s) => s.id === params.id);
      if (!saved) throw new HttpError(404, "SAVED_PLACE_NOT_FOUND", "저장한 장소를 찾을 수 없어요.");
      const mediaId = body?.mediaId;
      if (typeof mediaId !== "number" || !Number.isInteger(mediaId) || mediaId <= 0) {
        throw new HttpError(400, "INVALID_INPUT", "사진을 선택해 주세요.");
      }
      const url = ensureSavedPlacePhoto(ME_ID, mediaId);
      if (saved.photo) {
        throw new HttpError(409, "SAVED_PLACE_PHOTO_LIMIT", "사진은 한 장만 올릴 수 있어요.");
      }
      if (db.savedPlaces.some((s) => s.photo?.mediaId === mediaId)) {
        throw new HttpError(409, "PHOTO_ALREADY_ATTACHED", "이미 등록된 사진이에요.");
      }
      saved.photo = { id: nextId("sph"), mediaId, url, createdAt: new Date().toISOString() };
      return json201({ id: saved.photo.id, url: saved.photo.url, createdAt: saved.photo.createdAt });
    },
  },
  {
    /** 내 저장 장소의 사진 지우기. 사진 기록 · 저장소 파일까지 지웁니다 */
    method: "DELETE",
    path: "/api/v1/saved-places/:id/photos/:photoId",
    handler: ({ params }) => {
      const saved = mySaved().find((s) => s.id === params.id);
      if (!saved) throw new HttpError(404, "SAVED_PLACE_NOT_FOUND", "저장한 장소를 찾을 수 없어요.");
      if (!saved.photo || saved.photo.id !== params.photoId) {
        throw new HttpError(404, "SAVED_PLACE_PHOTO_NOT_FOUND", "사진을 찾을 수 없어요.");
      }
      const { mediaId } = saved.photo;
      saved.photo = null;
      deleteSavedPlaceMedia(mediaId);
      return undefined;
    },
  },

  {
    /** 내 저장 장소의 사진 바꾸기. 백엔드처럼 확인이 모두 끝난 뒤에만 바꾸므로 실패하면 기존 사진이 그대로 남습니다 */
    method: "PUT",
    path: "/api/v1/saved-places/:id/photos/:photoId",
    delay: 300,
    handler: ({ params, body }) => {
      const saved = mySaved().find((s) => s.id === params.id);
      if (!saved) throw new HttpError(404, "SAVED_PLACE_NOT_FOUND", "저장한 장소를 찾을 수 없어요.");
      if (!saved.photo || saved.photo.id !== params.photoId) {
        throw new HttpError(404, "SAVED_PLACE_PHOTO_NOT_FOUND", "사진을 찾을 수 없어요.");
      }
      const mediaId = body?.mediaId;
      if (typeof mediaId !== "number" || !Number.isInteger(mediaId) || mediaId <= 0) {
        throw new HttpError(400, "INVALID_INPUT", "사진을 선택해 주세요.");
      }
      const url = ensureSavedPlacePhoto(ME_ID, mediaId);
      if (db.savedPlaces.some((s) => s.photo?.mediaId === mediaId)) {
        throw new HttpError(409, "PHOTO_ALREADY_ATTACHED", "이미 등록된 사진이에요.");
      }
      const oldMediaId = saved.photo.mediaId;
      saved.photo = { id: saved.photo.id, mediaId, url, createdAt: new Date().toISOString() };
      deleteSavedPlaceMedia(oldMediaId);
      return { id: saved.photo.id, url: saved.photo.url, createdAt: saved.photo.createdAt };
    },
  },

  // ── 컬렉션 ──────────────────────────────────────────
  {
    /** 내 컬렉션: 백엔드처럼 공개 범위와 관계없이 내가 정한 순서 (#584) */
    method: "GET",
    path: "/api/v1/collections",
    includeErrorStatus: true,
    handler: (ctx) => myCollectionList(requireUser(ctx)),
  },
  {
    /**
     * 내 컬렉션 순서 바꾸기 (#584): 백엔드 PUT /collections/reorder와 같은 규칙, 200 새 순서의 내 컬렉션 목록.
     * 보낸 컬렉션을 보낸 순서대로 앞에, 보내지 않은 컬렉션(관리자 숨김 포함)은 기존 순서대로 뒤에 두고 0부터 다시 번호를 매깁니다.
     * 내 것이 아닌 컬렉션 · 없는 id · 중복은 건너뜁니다. PUT /collections/:id보다 먼저 둡니다.
     */
    method: "PUT",
    path: "/api/v1/collections/reorder",
    includeErrorStatus: true,
    handler: (ctx) => {
      const userId = requireUser(ctx);
      const ids = distinctStrings(ctx.body?.collectionIds);
      if (ids.length === 0) throw new HttpError(400, "NO_COLLECTION_SELECTED", "순서를 바꿀 컬렉션을 선택해 주세요.");
      const mine = db.collections.filter((c) => c.ownerId === userId).sort(byCollectionOrder);
      const front = ids.flatMap((id) => mine.filter((c) => c.id === id));
      [...front, ...mine.filter((c) => !front.includes(c))].forEach((c, i) => (c.sortOrder = i));
      return myCollectionList(userId);
    },
  },
  {
    method: "POST",
    path: "/api/v1/collections",
    includeErrorStatus: true,
    handler: (ctx) => {
      const userId = requireUser(ctx);
      const { body } = ctx;
      const price = parsePrice(body?.price);
      const title = String(body?.title ?? "").trim();
      if (!title) throw new HttpError(400, "NO_TITLE", "컬렉션 이름을 입력해 주세요.");
      if ([...title].length > COLLECTION_TITLE_MAX) {
        throw new HttpError(400, "TITLE_TOO_LONG", "컬렉션 이름은 30자까지 쓸 수 있어요.");
      }
      const description = String(body.description ?? "").trim();
      if ([...description].length > COLLECTION_DESCRIPTION_MAX) {
        throw new HttpError(400, "DESCRIPTION_TOO_LONG", "설명은 200자까지 쓸 수 있어요.");
      }
      const visibility = body.visibility ?? "PRIVATE";
      if (!VISIBILITIES.includes(visibility)) throw new HttpError(400, "INVALID_VISIBILITY", "공개 범위를 확인해 주세요.");
      const pinColor = body.pinColor ?? "GREEN";
      if (!PIN_COLORS.includes(pinColor)) throw new HttpError(400, "INVALID_PIN_COLOR", "핀 색을 확인해 주세요.");
      requirePublicPrice(price, visibility);
      if (price !== null) requireSeller(userId);
      const row: CollectionRow = {
        id: randomUUID(),
        ownerId: userId,
        title,
        description,
        coverImageUrl: null,
        visibility,
        pinColor,
        createdAt: new Date().toISOString(),
        price,
        saleEnabled: false,
        // 새 컬렉션은 맨 아래 (#584)
        sortOrder: nextCollectionOrder(userId),
      };
      db.collections.push(row);
      return new RawResponse(201, { "Content-Type": "application/json; charset=utf-8" }, JSON.stringify(collectionDto(row, userId)));
    },
  },
  {
    method: "GET",
    path: "/api/v1/collections/:id",
    includeErrorStatus: true,
    handler: (ctx) => {
      const viewer = currentUserId(ctx);
      const c = collectionOr404(ctx.params.id, viewer);
      const mine = viewer ? new Set(mySaved(viewer).map((s) => s.placeId)) : new Set<string>();
      const preview = isLockedCollection(c, viewer);
      const ids = preview ? publicCollectionPlaceIds(c) : collectionPlaceIds(c).filter((id) => {
        const p = findPlace(id);
        return p && (p.visibility === "PUBLIC" || (viewer !== null && p.ownerId === viewer));
      });
      const visible = preview ? ids.slice(0, PREVIEW_COUNT) : ids;
      const kept = viewer ? activePurchase(c.id, viewer) : undefined;
      const myRating = kept ? db.ratings.find((r) => r.collectionId === c.id && r.userId === viewer)?.score ?? null : null;
      return {
        ...collectionDto(c, viewer),
        canPurchase: false,
        places: visible.map((id) => ({ ...placeDto(findPlace(id)!), savedByMe: mine.has(id) })),
        lockedPlaceCount: ids.length - visible.length,
        myRating,
      };
    },
  },
  {
    /** 컬렉션 수정: 백엔드처럼 PUT(여러 항목을 함께 바꿈), 보내지 않은 항목은 그대로 둡니다. */
    method: "PUT",
    path: "/api/v1/collections/:id",
    includeErrorStatus: true,
    handler: (ctx) => {
      const userId = requireUser(ctx);
      const { params, body } = ctx;
      const c = myCollectionOr404(params.id, userId);
      const title = body?.title == null ? c.title : String(body.title).trim();
      const description = body?.description == null ? c.description : String(body.description).trim();
      if (!title) throw new HttpError(400, "NO_TITLE", "컬렉션 이름을 입력해 주세요.");
      if ([...title].length > COLLECTION_TITLE_MAX) throw new HttpError(400, "TITLE_TOO_LONG", "컬렉션 이름은 30자까지 쓸 수 있어요.");
      if ([...description].length > COLLECTION_DESCRIPTION_MAX) throw new HttpError(400, "DESCRIPTION_TOO_LONG", "설명은 200자까지 쓸 수 있어요.");
      const visibility = body?.visibility ?? c.visibility;
      const pinColor = body?.pinColor ?? c.pinColor;
      if (!VISIBILITIES.includes(visibility)) throw new HttpError(400, "INVALID_VISIBILITY", "공개 범위를 확인해 주세요.");
      if (!PIN_COLORS.includes(pinColor)) throw new HttpError(400, "INVALID_PIN_COLOR", "핀 색을 확인해 주세요.");
      const pinIcon = typeof body?.pinIcon === "string" ? body.pinIcon.trim() || null : c.pinIcon;
      if (pinIcon && [...pinIcon].length > 30) throw new HttpError(400, "PIN_ICON_TOO_LONG", "핀 아이콘을 확인해 주세요.");
      const price = body?.price === undefined ? c.price ?? null : parsePrice(body.price);
      const sale = body?.saleStatus;
      if (sale != null && (price === null || (sale !== "PAUSED" && sale !== "ON_SALE"))) invalidSaleStatus();
      requirePublicPrice(price, visibility);
      if (sale === "ON_SALE" || (price !== null && price !== (c.price ?? null))) requireSeller(userId);
      const remove = new Set(distinctStrings(body?.removePlaceIds));
      const eligible = publicCollectionPlaceIds(c).filter((id) => !remove.has(id)).length;
      if (sale === "ON_SALE" && eligible < 3) {
        throw new HttpError(409, "COLLECTION_NOT_READY_FOR_SALE", "판매할 수 있는 공개 장소가 3곳 이상 필요해요.");
      }
      const saleEnabled = price !== null && eligible >= 3 && (sale === "ON_SALE" || (sale == null && c.saleEnabled === true));
      Object.assign(c, { title, description, visibility, pinColor, pinIcon, price, saleEnabled,
        isListed: typeof body?.isListed === "boolean" ? body.isListed : c.isListed });
      for (const s of mySaved(userId)) {
        if (remove.has(s.placeId)) s.collectionIds = s.collectionIds.filter((id) => id !== c.id);
      }
      return collectionDto(c, userId);
    },
  },
  {
    /**
     * 컬렉션에 장소 담기 (#287): 백엔드 POST /collections/{id}/items와 같은 검증 · 오류 코드, 200 CollectionDto.
     * 내 지도에 저장한 장소만 담고, 하나라도 아니면 아무것도 담지 않습니다. 이미 담긴 장소는 건너뛰고,
     * 새 장소는 보낸 순서대로 맨 뒤에 붙습니다. 오류 순서도 백엔드와 같습니다(입력 → 컬렉션 → 저장 여부).
     */
    method: "POST",
    path: "/api/v1/collections/:id/items",
    includeErrorStatus: true,
    handler: (ctx) => {
      const userId = requireUser(ctx);
      const { params, body } = ctx;
      const placeIds = distinctStrings(body?.placeIds);
      if (placeIds.length === 0) throw new HttpError(400, "NO_PLACE_SELECTED", "담을 장소를 선택해 주세요.");
      if (placeIds.length > MAX_PLACES_PER_ADD) {
        throw new HttpError(400, "TOO_MANY_PLACES", `한 번에 ${MAX_PLACES_PER_ADD}곳까지 담을 수 있어요.`);
      }
      const c = myCollectionOr404(params.id, userId);
      const saved = new Map(mySaved(userId).map((s) => [s.placeId, s]));
      if (!placeIds.every((id) => saved.has(id))) {
        throw new HttpError(400, "PLACE_NOT_SAVED", "내 지도에 저장한 장소만 담을 수 있어요.");
      }
      const order = collectionPlaceIds(c);
      for (const id of placeIds) {
        const s = saved.get(id)!;
        if (s.collectionIds.includes(c.id)) continue;
        s.collectionIds = [...s.collectionIds, c.id];
        order.push(id);
      }
      c.placeOrder = order;
      return collectionDto(c, userId);
    },
  },
  {
    /**
     * 컬렉션 장소 순서 바꾸기 (#289): 백엔드 PUT /collections/{id}/items/reorder와 같은 규칙, 200 CollectionDto.
     * 보낸 장소를 보낸 순서대로 앞에, 보내지 않은 장소는 기존 순서대로 뒤에 둡니다.
     * 컬렉션에 없는 장소 · 중복은 건너뜁니다.
     */
    method: "PUT",
    path: "/api/v1/collections/:id/items/reorder",
    includeErrorStatus: true,
    handler: (ctx) => {
      const userId = requireUser(ctx);
      const { params, body } = ctx;
      const placeIds = distinctStrings(body?.placeIds);
      if (placeIds.length === 0) throw new HttpError(400, "NO_PLACE_SELECTED", "순서를 바꿀 장소를 선택해 주세요.");
      const c = myCollectionOr404(params.id, userId);
      const current = collectionPlaceIds(c);
      const front = placeIds.filter((id) => current.includes(id));
      c.placeOrder = [...front, ...current.filter((id) => !front.includes(id))];
      return collectionDto(c, userId);
    },
  },
  {
    /**
     * 유료 컬렉션 별점. 환불되지 않은 구매가 있어야 하고 한 사람당 하나입니다.
     * 다시 보내면 점수를 바꿉니다. 환불이 끝나면 그 점수는 빠집니다.
     */
    method: "PUT",
    path: "/api/v1/collections/:id/rating",
    includeErrorStatus: true,
    handler: (ctx) => {
      const userId = requireUser(ctx);
      const score = parseRating(ctx.body?.score);
      const c = db.collections.find((col) => col.id === ctx.params.id);
      if (!c || !collectionMemberActive(c.ownerId)) {
        throw new HttpError(404, "COLLECTION_NOT_FOUND", "컬렉션을 찾을 수 없어요.");
      }
      const purchased = activePurchase(c.id, userId) != null;
      if (!purchased && c.hiddenAt && c.ownerId !== userId) {
        throw new HttpError(404, "COLLECTION_NOT_FOUND", "컬렉션을 찾을 수 없어요.");
      }
      if (c.price == null) {
        throw new HttpError(400, "RATING_PAID_ONLY", "유료 컬렉션에만 별점을 남길 수 있어요.");
      }
      if (!purchased) {
        throw new HttpError(403, "RATING_REQUIRES_PURCHASE", "구매를 유지한 사람만 별점을 남길 수 있어요.");
      }
      const existing = db.ratings.find((r) => r.collectionId === c.id && r.userId === userId);
      if (existing) existing.score = score;
      else db.ratings.push({ collectionId: c.id, userId, score });
      return { score, ...collectionCommerce(c.id) };
    },
  },
  { method: "POST", path: "/api/v1/collections/:id/purchase", handler: rejectCollectionPurchase, includeErrorStatus: true },
  {
    /** 컬렉션 삭제는 저장한 장소를 지우지 않고 연결만 끊습니다. */
    method: "DELETE",
    path: "/api/v1/collections/:id",
    includeErrorStatus: true,
    handler: (ctx) => {
      const c = myCollectionOr404(ctx.params.id, requireUser(ctx), false);
      db.collections = db.collections.filter((col) => col.id !== c.id);
      for (const s of mySaved()) s.collectionIds = s.collectionIds.filter((id) => id !== c.id);
      return undefined;
    },
  },
];
