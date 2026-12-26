import type { Place } from "@/entities/place";
import type { CreatePostItem, Post, PostAuthor, PostItem } from "@/entities/post";
import type { Visibility } from "@/shared/config/visibility";
import { DEFAULT_VIEW, sameView, type CropView } from "@/shared/lib/crop";

/** 고른 사진 한 장 */
export interface DraftPhoto {
  key: string;
  /** 화면 미리보기 주소. 자른 뒤에는 자른 사진(blob:), 자르기 전에는 기기 원본(blob:). 수정의 원래 사진은 서버 주소 */
  url: string;
  /** 올릴 파일. 자른 뒤에는 자른 사진, 자르기 전에는 기기 원본. 수정의 원래 사진은 없음 (이미 올림) */
  file?: File;
  /** 이미 올린 사진의 id (수정할 때 원래 있던 사진, #327). 있으면 다시 올리지 않고 이 id로 보냄 */
  mediaFileId?: number;
  /**
   * 자르기 전 원본과 고른 위치. 사진 선택에서 [다음]을 누를 때 1:1로 잘라 채움 (applyCrops)
   * 사진 선택으로 돌아오면 원본으로 위치를 다시 맞춤. 수정의 원래 사진(이미 올린 사진)은 없음
   */
  source?: { url: string; file?: File; view: CropView };
}

/** 게시물 사진 비율 (가로/세로). 피드 · 미리보기 · 프로필 격자 모두 정사각형 */
export const POST_PHOTO_ASPECT = 1;

/** 사진 선택 화면에서 보여 줄 원본 주소 (자른 사진이면 자르기 전 원본) */
export function sourceUrlOf(photo: DraftPhoto): string {
  return photo.source?.url ?? photo.url;
}

/** 위치를 맞출 수 있는 사진인지. 이미 올린 사진(수정의 원래 사진)은 원본이 없어 그대로 씀 */
export function isCroppable(photo: DraftPhoto): boolean {
  return photo.mediaFileId == null;
}

/** 지금 고른 위치: 사진 선택에서 바꾼 값 → 지난번에 자른 위치 → 가운데 */
export function viewOf(photo: DraftPhoto, views: ReadonlyMap<string, CropView>): CropView {
  return views.get(photo.key) ?? photo.source?.view ?? DEFAULT_VIEW;
}

/**
 * 사진 선택의 [다음]: 고른 위치대로 1:1로 잘라 미리보기 · 올릴 파일을 자른 사진으로 바꿈
 * - 이미 올린 사진과, 지난번과 같은 위치로 자른 사진은 그대로 둠 (다시 자르지 않음)
 * - 한 장씩 차례로 자름 (큰 사진 여러 장을 한꺼번에 읽으면 휴대폰 메모리가 모자람)
 * 자르기 · 미리보기 주소 만들기는 받아서 씀 (브라우저 없이 테스트)
 */
export async function applyCrops(
  photos: DraftPhoto[],
  views: ReadonlyMap<string, CropView>,
  deps: { crop: (source: { url: string; file?: File }, view: CropView) => Promise<File>; toUrl: (file: File) => string },
): Promise<DraftPhoto[]> {
  const result: DraftPhoto[] = [];
  for (const photo of photos) {
    const view = viewOf(photo, views);
    if (!isCroppable(photo) || (photo.source && sameView(photo.source.view, view))) {
      result.push(photo);
      continue;
    }
    const source = photo.source ?? { url: photo.url, file: photo.file };
    const file = await deps.crop(source, view);
    result.push({ key: photo.key, url: deps.toUrl(file), file, source: { url: source.url, file: source.file, view } });
  }
  return result;
}

/**
 * 게시물 항목 하나 (#308). 게시물은 사진 · 텍스트를 이 순서대로 나열함
 * 장소는 항목마다 0~1개 붙이는 속성이고, 장소가 같아도 묶지 않음
 */
export type DraftItem =
  | { kind: "photo"; key: string; photo: DraftPhoto; place: Place | null; caption: string }
  | { kind: "note"; key: string; place: Place | null; text: string };

/** 백엔드에 보낼 항목 하나 (CreateFeedRequest.items[]). 게시 요청 타입을 그대로 써서 계약이 바뀌면 함께 따라감 */
export type DraftItemInput = CreatePostItem;

/** 사진 10장 · 텍스트 10개 따로 셈, 한마디 · 텍스트 500자 (백엔드 Feed.MAX_PHOTOS · MAX_NOTES · MAX_ITEM_TEXT) */
export const MAX_PHOTOS = 10;
export const MAX_NOTES = 10;
export const MAX_ITEM_TEXT = 500;

// 항목 key 번호. 모듈에 하나만 둬서 화면을 다시 열어도 겹치지 않음 (업로드 기억 · React key로 씀)
let seq = 0;
export function newKey(prefix: string): string {
  seq += 1;
  return `${prefix}-${seq}`;
}

export function photoItem(photo: DraftPhoto): DraftItem {
  return { kind: "photo", key: photo.key, photo, place: null, caption: "" };
}

export function noteItem(): DraftItem {
  return { kind: "note", key: newKey("note"), place: null, text: "" };
}

export function photosOf(items: DraftItem[]): DraftPhoto[] {
  return items.flatMap((i) => (i.kind === "photo" ? [i.photo] : []));
}

export function countOf(items: DraftItem[], kind: DraftItem["kind"]): number {
  return items.filter((i) => i.kind === kind).length;
}

/**
 * 사진 선택 결과를 항목에 반영: 고른 사진은 남기고(장소 · 본문 그대로), 빠진 사진은 지우고, 새 사진은 끝에 붙임
 * 텍스트는 그대로 둠
 */
export function syncPhotos(items: DraftItem[], photos: DraftPhoto[]): DraftItem[] {
  const byKey = new Map(photos.map((p) => [p.key, p]));
  // 남긴 사진도 위치를 다시 맞췄으면 자른 사진이 바뀌므로 새 사진으로 바꿔 끼움
  const kept = items.flatMap((i): DraftItem[] => {
    if (i.kind === "note") return [i];
    const photo = byKey.get(i.key);
    return photo ? [{ ...i, photo }] : [];
  });
  const existing = new Set(kept.map((i) => i.key));
  return [...kept, ...photos.filter((p) => !existing.has(p.key)).map(photoItem)];
}

export function updateItem(
  items: DraftItem[],
  key: string,
  patch: Partial<{ place: Place | null; caption: string; text: string }>,
): DraftItem[] {
  return items.map((i) => (i.key === key ? ({ ...i, ...patch } as DraftItem) : i));
}

export function removeItem(items: DraftItem[], key: string): DraftItem[] {
  return items.filter((i) => i.key !== key);
}

/** 순서 바꾸기. 범위를 벗어나면 그대로 */
export function moveItem(items: DraftItem[], from: number, to: number): DraftItem[] {
  if (to < 0 || to >= items.length) return items;
  const next = items.slice();
  const [item] = next.splice(from, 1);
  next.splice(to, 0, item);
  return next;
}

/**
 * [이전 장소] 드롭다운: 지금 쓰고 있는 게시물의 다른 항목(사진 · 텍스트)에 붙인 장소를 중복 없이
 * 순서는 바로 앞 항목부터 거꾸로(가까운 것 먼저), 그다음 뒤쪽 항목. 지금 항목에 붙인 장소는 뺌
 * 작성 중인 항목(메모리)에서만 만들고 어디에도 저장하지 않음. 예전 게시물의 장소는 절대 넣지 않음 (#324)
 */
export function sessionPlaces(items: DraftItem[], index: number): Place[] {
  const own = items[index]?.place?.id;
  const order = [...items.slice(0, index).reverse(), ...items.slice(index + 1)];
  const seen = new Set<string>(own ? [own] : []);
  return order.flatMap((i) => {
    if (!i.place || seen.has(i.place.id)) return [];
    seen.add(i.place.id);
    return [i.place];
  });
}

/** 장소가 없는 사진 수 (텍스트는 제외). [같은 장소 붙이기]를 쓸 수 있는지 정하는 데 씀 (#651) */
export function photosWithoutPlace(items: DraftItem[]): number {
  return items.filter((i) => i.kind === "photo" && !i.place).length;
}

/**
 * [같은 장소 붙이기] (#651): 장소가 없는 사진에만 같은 장소를 붙임 (한 번 적용, 이후 추가한 사진은 건드리지 않음)
 * 이미 장소가 있는 사진은 덮어쓰지 않고, 텍스트 항목은 대상이 아님
 * @returns applied 붙인 사진 수, kept 이미 장소가 있어 그대로 둔 사진 수
 */
export function applyPlaceToEmptyPhotos(
  items: DraftItem[],
  place: Place,
): { items: DraftItem[]; applied: number; kept: number } {
  let applied = 0;
  let kept = 0;
  const next = items.map((i) => {
    if (i.kind !== "photo") return i;
    if (i.place) {
      kept++;
      return i;
    }
    applied++;
    return { ...i, place };
  });
  return { items: next, applied, kept };
}

/** [이전 한마디 가져오기]: 앞쪽 사진 중 가장 가까운, 본문이 있는 사진의 본문. 글자만 복사함(원본과 연결하지 않음) */
export function previousCaption(items: DraftItem[], index: number): string | null {
  for (let i = index - 1; i >= 0; i--) {
    const item = items[i];
    if (item.kind === "photo" && item.caption.trim()) return item.caption;
  }
  return null;
}

/**
 * 게시 전 확인 (백엔드 규칙과 같음). 문제없으면 null
 * 1. 텍스트 글 필수 → 2. 한마디 · 텍스트 500자
 * → 3. 본문: 나누기를 끄면 게시물 본문 필수, 켜면 게시물 본문 · 한마디 · 텍스트 중 글이 하나는 있어야 함
 */
export function publishError(content: string, split: boolean, items: DraftItem[]): string | null {
  if (items.some((i) => i.kind === "note" && !i.text.trim())) return "텍스트 내용을 써 주세요.";
  if (items.some((i) => [...(i.kind === "note" ? i.text : split ? i.caption : "")].length > MAX_ITEM_TEXT)) {
    return `한마디와 텍스트는 ${MAX_ITEM_TEXT}자까지 쓸 수 있어요.`;
  }
  if (!split) return content.trim() ? null : "본문을 입력해 주세요.";
  const anyText = content.trim() || items.some((i) => (i.kind === "note" ? i.text : i.caption).trim());
  return anyText ? null : "본문이나 한마디, 텍스트 중 하나는 써 주세요.";
}

/**
 * 게시할 때 보낼 항목 (#308). 한마디는 본문 나누기를 켰을 때만 보내고(끄면 null, 백엔드가 거절하므로), 빈 본문도 null
 *
 * @param mediaIds 사진 key → 올린 사진 id
 */
export function toItemInputs(items: DraftItem[], mediaIds: Map<string, number>, split: boolean): DraftItemInput[] {
  return items.map((i) =>
    i.kind === "photo"
      ? {
          type: "PHOTO",
          mediaFileId: mediaIds.get(i.key) as number,
          placeId: i.place?.id ?? null,
          caption: split ? i.caption.trim() || null : null,
        }
      : { type: "NOTE", placeId: i.place?.id ?? null, text: i.text.trim() },
  );
}

/** 써 둔 한마디가 있는지. [사진마다 한마디 쓰기]를 끌 때 숨겨지고 안 보내진다고 먼저 알림 */
export function hasCaptions(items: DraftItem[]): boolean {
  return items.some((i) => i.kind === "photo" && i.caption.trim() !== "");
}

/** "사진 3 · 텍스트 1 · 장소 2곳" — 본문 화면의 항목 요약 */
export function summarizeItems(items: DraftItem[]): string {
  const places = new Set(items.flatMap((i) => (i.place ? [i.place.id] : []))).size;
  return [`사진 ${countOf(items, "photo")}`, `텍스트 ${countOf(items, "note")}`, `장소 ${places}곳`].join(" · ");
}

/**
 * 게시 전 미리보기 (#324): 작성 중인 내용을 피드 게시물 모양으로 바꿈. 피드 카드(PostCard)를 그대로 써서 실제 피드처럼 보여 줌
 * 게시할 때 보낼 값과 같은 규칙: 한마디는 [사진마다 한마디 쓰기]를 켰을 때만, 빈 글은 없음, 게시물 장소는 항목 장소를 중복 없이
 * 사진 주소는 아직 올리기 전이라 기기 미리보기 주소(blob:)를 씀 (수정의 원래 사진은 서버 주소)
 */
export function toPreviewPost(
  draft: { items: DraftItem[]; content: string; split: boolean; visibility: Visibility },
  author: PostAuthor,
): Post {
  const items: PostItem[] = draft.items.map((i) =>
    i.kind === "photo"
      ? {
          type: "photo",
          url: i.photo.url,
          placeId: i.place?.id ?? null,
          caption: draft.split && i.caption.trim() ? i.caption : null,
          mediaFileId: i.photo.mediaFileId ?? null,
        }
      : { type: "note", placeId: i.place?.id ?? null, text: i.text.trim() },
  );
  const places = draft.items.flatMap((i) => (i.place ? [i.place] : [])).filter((p, k, all) => all.findIndex((q) => q.id === p.id) === k);
  const content = draft.content.trim() ? draft.content : "";
  const firstText = items.map((i) => (i.type === "note" ? i.text : (i.caption ?? ""))).find((t) => t.trim()) ?? "";
  return {
    id: "preview",
    author,
    photos: items.flatMap((i) => (i.type === "photo" ? [{ url: i.url, placeId: i.placeId }] : [])),
    items,
    places,
    content,
    splitContent: draft.split,
    previewText: content || firstText,
    visibility: draft.visibility,
    likeCount: 0,
    commentCount: 0,
    isLiked: false,
    isBookmarked: false,
    createdAt: new Date().toISOString(),
  };
}

/**
 * 수정 화면의 처음 내용 (#327): 원래 게시물을 작성 화면의 초안으로 바꿈
 * - 원래 사진은 다시 올리지 않도록 사진 id(mediaFileId)를 들고 감. 게시할 때 이 id로 그대로 보냄
 * - 장소는 게시물 장소 목록에서 찾음. 그사이 지워졌거나 볼 수 없게 된 장소(응답에서 null)는 빈 칸
 * - 본문 · 한마디 쓰기 · 공개 범위도 그대로
 * 사진 id가 없는 사진이 있으면(남의 글 · 예전 응답) 수정할 수 없어 null
 */
export function fromPost(post: Post): { items: DraftItem[]; content: string; split: boolean; visibility: Visibility } | null {
  if (post.items.some((i) => i.type === "photo" && i.mediaFileId == null)) return null;
  const placeOf = (id: string | null) => (id ? (post.places.find((p) => p.id === id) ?? null) : null);
  const items: DraftItem[] = post.items.map((i) =>
    i.type === "photo"
      ? {
          kind: "photo",
          key: newKey("photo"),
          photo: { key: "", url: i.url, mediaFileId: i.mediaFileId as number },
          place: placeOf(i.placeId),
          caption: i.caption ?? "",
        }
      : { kind: "note", key: newKey("note"), place: placeOf(i.placeId), text: i.text },
  );
  // 사진 key는 항목 key와 같아야 함 (syncPhotos · 업로드 기억이 key로 사진을 찾음)
  for (const item of items) if (item.kind === "photo") item.photo.key = item.key;
  return { items, content: post.content, split: post.splitContent, visibility: post.visibility };
}

/** 이미 올린 사진(원래 있던 사진)의 key → 사진 id. 업로드 기억에 미리 넣어 다시 올리지 않게 함 (#327) */
export function uploadedIdsOf(items: DraftItem[]): Map<string, number> {
  return new Map(items.flatMap((i) => (i.kind === "photo" && i.photo.mediaFileId != null ? [[i.key, i.photo.mediaFileId] as const] : [])));
}

/** 바뀐 내용 비교용 모양: 항목 순서 · 종류 · 사진(주소 · 사진 id) · 장소 · 한마디 · 텍스트, 본문, 한마디 쓰기, 공개 범위 */
function snapshot(d: { items: DraftItem[]; content: string; split: boolean; visibility: Visibility }): string {
  return JSON.stringify([
    d.items.map((i) =>
      i.kind === "photo" ? ["p", i.photo.url, i.photo.mediaFileId ?? null, i.place?.id ?? null, i.caption] : ["n", i.place?.id ?? null, i.text],
    ),
    d.content,
    d.split,
    d.visibility,
  ]);
}

/**
 * 나갈 때 "그만둘까요?"를 물을지 (#335)
 * - 작성(initial 없음): 사진 · 텍스트 · 본문 중 하나라도 있으면
 * - 수정: 원래 내용과 하나라도 다르면 (순서 · 장소 · 한마디 · 텍스트 · 본문 · 한마디 쓰기 · 공개 범위)
 */
export function hasDraftChanges(
  initial: { items: DraftItem[]; content: string; split: boolean; visibility: Visibility } | null,
  current: { items: DraftItem[]; content: string; split: boolean; visibility: Visibility },
): boolean {
  if (!initial) return current.items.length > 0 || current.content.trim() !== "";
  return snapshot(initial) !== snapshot(current);
}
