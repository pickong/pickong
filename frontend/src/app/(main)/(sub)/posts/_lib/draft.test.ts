import { describe, expect, it } from "vitest";
import type { Place } from "@/entities/place";
import type { Post } from "@/entities/post";
import {
  applyPlaceToEmptyPhotos,
  photosWithoutPlace,
  fromPost,
  hasCaptions,
  hasDraftChanges,
  moveItem,
  newKey,
  noteItem,
  photoItem,
  previousCaption,
  publishError,
  sessionPlaces,
  summarizeItems,
  toPreviewPost,
  syncPhotos,
  applyCrops,
  sourceUrlOf,
  toItemInputs,
  updateItem,
  uploadedIdsOf,
  type DraftItem,
  type DraftPhoto,
} from "./draft";

const place = (id: string) => ({ id, name: id }) as Place;
const cafe = place("cafe");
const food = place("food");
const photo = (key: string): DraftPhoto => ({ key, url: `/p/${key}.jpg` });
const pItem = (key: string, p: Place | null, caption = ""): DraftItem => ({ ...photoItem(photo(key)), place: p, caption }) as DraftItem;
const nItem = (key: string, p: Place | null, text: string): DraftItem => ({ kind: "note", key, place: p, text });

// 카페 사진 → 식당 텍스트 → 카페 사진(본문 없음)
const items = [pItem("1", cafe, "라떼"), nItem("n", food, "웨이팅 2시간"), pItem("2", cafe)];

describe("사진 선택 반영 (syncPhotos)", () => {
  it("남긴 사진은 장소 · 본문 그대로, 뺀 사진은 지우고, 새 사진은 끝에. 텍스트는 그대로", () => {
    const next = syncPhotos(items, [photo("2"), photo("3")]);
    expect(next.map((i) => i.key)).toEqual(["n", "2", "3"]);
    expect(next[1]).toMatchObject({ place: cafe });
  });

  it("남긴 사진의 위치를 다시 맞췄으면 항목의 사진을 새로 자른 사진으로 바꾼다 (장소 · 본문은 그대로)", () => {
    const recropped = { ...photo("1"), url: "blob:new" };
    const next = syncPhotos(items, [recropped, photo("2")]);
    expect(next[0]).toMatchObject({ key: "1", place: cafe, caption: "라떼", photo: { url: "blob:new" } });
  });
});

describe("사진 자르기 반영 (applyCrops)", () => {
  const view = { zoom: 1, x: 0.5, y: 0.2 };
  const fakeDeps = () => {
    const calls: { url: string; view: typeof view }[] = [];
    let n = 0;
    return {
      calls,
      deps: {
        crop: async (source: { url: string }, v: typeof view) => {
          calls.push({ url: source.url, view: v });
          return new File(["x"], "photo.jpg", { type: "image/jpeg" });
        },
        toUrl: () => `blob:cropped-${(n += 1)}`,
      },
    };
  };

  it("처음 고른 사진은 고른 위치(없으면 가운데)로 잘라 미리보기 · 파일을 바꾸고 원본을 기억한다", async () => {
    const { calls, deps } = fakeDeps();
    const [a, b] = await applyCrops([photo("a"), photo("b")], new Map([["a", view]]), deps);
    expect(calls).toEqual([
      { url: "/p/a.jpg", view },
      { url: "/p/b.jpg", view: { zoom: 1, x: 0.5, y: 0.5 } },
    ]);
    expect(a).toMatchObject({ key: "a", url: "blob:cropped-1", source: { url: "/p/a.jpg", view } });
    expect(a.file).toBeInstanceOf(File);
    expect(sourceUrlOf(a)).toBe("/p/a.jpg");
    expect(b.url).toBe("blob:cropped-2");
  });

  it("같은 위치로 이미 자른 사진은 다시 자르지 않고, 위치를 바꾸면 원본에서 다시 자른다", async () => {
    const { calls, deps } = fakeDeps();
    const [cropped] = await applyCrops([photo("a")], new Map([["a", view]]), deps);

    const same = await applyCrops([cropped], new Map(), deps);
    expect(same[0]).toBe(cropped);

    const moved = { zoom: 2, x: 0.5, y: 0.5 };
    const [again] = await applyCrops([cropped], new Map([["a", moved]]), deps);
    expect(calls.at(-1)).toEqual({ url: "/p/a.jpg", view: moved });
    expect(again.source).toMatchObject({ url: "/p/a.jpg", view: moved });
  });

  it("이미 올린 사진(수정의 원래 사진)은 원본이 없어 그대로 둔다", async () => {
    const { calls, deps } = fakeDeps();
    const uploaded = { ...photo("old"), mediaFileId: 7 };
    const [kept] = await applyCrops([uploaded], new Map([["old", view]]), deps);
    expect(kept).toBe(uploaded);
    expect(calls).toEqual([]);
  });
});

describe("이전 장소 · 본문 가져오기", () => {
  it("이전 장소 목록: 이 게시물의 다른 항목 장소를 가까운 앞 항목부터 중복 없이, 자기 장소는 뺌", () => {
    // 2번 사진: 가까운 앞 항목부터 → 식당(1번 텍스트), 카페(0번 사진). 자기 장소(카페)는 빼므로 식당만
    expect(sessionPlaces(items, 2).map((p) => p.id)).toEqual(["food"]);
    // 0번: 앞 항목이 없으면 뒤쪽 항목의 장소, 자기 장소(카페)는 뺌
    expect(sessionPlaces(items, 0).map((p) => p.id)).toEqual(["food"]);
    const three = [pItem("a", null), pItem("b", cafe), nItem("c", food, "글"), pItem("d", cafe), pItem("e", null)];
    expect(sessionPlaces(three, 4).map((p) => p.id)).toEqual(["cafe", "food"]);
    expect(sessionPlaces(three, 0).map((p) => p.id)).toEqual(["cafe", "food"]);
    expect(sessionPlaces([pItem("x", null)], 0)).toEqual([]);
  });

  it("본문은 앞쪽 사진 중 본문이 있는 가장 가까운 사진 것 (텍스트는 건너뜀)", () => {
    expect(previousCaption(items, 2)).toBe("라떼");
    expect(previousCaption(items, 1)).toBe("라떼");
    expect(previousCaption(items, 0)).toBeNull();
  });

  it("가져온 본문은 글자만 복사라 고쳐도 원본이 바뀌지 않음", () => {
    const copied = updateItem(items, "2", { caption: `${previousCaption(items, 2)} 두 번째` });
    expect(copied[0]).toMatchObject({ caption: "라떼" });
    expect(copied[2]).toMatchObject({ caption: "라떼 두 번째" });
  });
});

describe("장소 없는 사진에 같은 장소 붙이기 (#651)", () => {
  const mixed = [pItem("a", null), pItem("b", cafe), nItem("n", null, "글"), pItem("c", null)];

  it("장소가 없는 사진에만 붙이고, 이미 장소가 있는 사진은 덮어쓰지 않음", () => {
    const r = applyPlaceToEmptyPhotos(mixed, food);
    expect(r.items.map((i) => i.place?.id ?? null)).toEqual(["food", "cafe", null, "food"]);
    expect(r.applied).toBe(2);
    expect(r.kept).toBe(1);
  });

  it("텍스트 항목은 장소가 없어도 붙이지 않음", () => {
    const r = applyPlaceToEmptyPhotos(mixed, food);
    expect(r.items[2]).toMatchObject({ kind: "note", place: null });
  });

  it("원본 항목은 바뀌지 않고, 장소가 있던 사진은 같은 객체로 유지됨", () => {
    const r = applyPlaceToEmptyPhotos(mixed, food);
    expect(mixed[0].place).toBeNull();
    expect(r.items[1]).toBe(mixed[1]);
  });

  it("붙일 사진이 없으면 아무것도 바꾸지 않음 (사진 없음, 모두 장소 있음)", () => {
    const allSet = [pItem("a", cafe), nItem("n", null, "글")];
    expect(applyPlaceToEmptyPhotos([], food)).toEqual({ items: [], applied: 0, kept: 0 });
    const r = applyPlaceToEmptyPhotos(allSet, food);
    expect(r).toMatchObject({ applied: 0, kept: 1 });
    expect(r.items).toEqual(allSet);
  });

  it("장소 없는 사진 수는 텍스트를 세지 않음", () => {
    expect(photosWithoutPlace(mixed)).toBe(2);
    expect(photosWithoutPlace([nItem("n", null, "글")])).toBe(0);
    expect(photosWithoutPlace([])).toBe(0);
  });
});

describe("publishError", () => {
  it("본문 나누기 끔: 게시물 본문 필수", () => {
    expect(publishError(" ", false, items)).toBe("본문을 입력해 주세요.");
    expect(publishError("본문", false, items)).toBeNull();
  });

  it("본문 나누기 켬: 게시물 본문 없이 한마디 · 텍스트만 있어도 됨, 글이 하나도 없으면 안 됨", () => {
    expect(publishError("", true, [pItem("1", null, "한마디")])).toBeNull();
    expect(publishError("", true, [nItem("n", null, "메모")])).toBeNull();
    expect(publishError("", true, [pItem("1", null)])).toBe("본문이나 한마디, 텍스트 중 하나는 써 주세요.");
  });

  it("텍스트 글 필수, 한마디 · 텍스트 500자", () => {
    expect(publishError("본문", false, [nItem("n", null, " ")])).toBe("텍스트 내용을 써 주세요.");
    expect(publishError("본문", false, [nItem("n", null, "가".repeat(501))])).toContain("500자");
    // 본문 나누기를 끄면 한마디는 보내지 않으므로 길이도 보지 않음
    expect(publishError("본문", false, [pItem("1", null, "가".repeat(501))])).toBeNull();
  });
});

describe("toItemInputs", () => {
  const ids = new Map([
    ["1", 101],
    ["2", 102],
  ]);

  it("항목 순서 그대로, 사진은 사진 id · 장소 · 본문(빈 칸 null), 텍스트는 글 · 장소", () => {
    expect(toItemInputs(items, ids, true)).toEqual([
      { type: "PHOTO", mediaFileId: 101, placeId: "cafe", caption: "라떼" },
      { type: "NOTE", placeId: "food", text: "웨이팅 2시간" },
      { type: "PHOTO", mediaFileId: 102, placeId: "cafe", caption: null },
    ]);
  });

  it("본문 나누기를 끄면 써 둔 한마디도 보내지 않음 (백엔드가 거절함)", () => {
    expect(toItemInputs(items, ids, false).map((i) => (i.type === "PHOTO" ? i.caption : "note"))).toEqual([null, "note", null]);
  });
});

describe("hasCaptions", () => {
  it("써 둔 한마디가 하나라도 있으면 true (공백뿐이면 없는 것, 텍스트는 세지 않음)", () => {
    expect(hasCaptions(items)).toBe(true);
    expect(hasCaptions([pItem("1", null, "  "), nItem("n", null, "글")])).toBe(false);
  });
});

describe("기타", () => {
  it("순서 바꾸기 · key는 매번 다름 · 요약", () => {
    expect(moveItem(items, 2, 0).map((i) => i.key)).toEqual(["2", "1", "n"]);
    expect(moveItem(items, 0, -1)).toBe(items);
    expect(new Set(Array.from({ length: 30 }, () => newKey("x"))).size).toBe(30);
    expect(noteItem().kind).toBe("note");
    expect(summarizeItems(items)).toBe("사진 2 · 텍스트 1 · 장소 2곳");
  });
});

describe("toPreviewPost (#324)", () => {
  const me = { id: "u1", username: "me", nickname: "me", profileImageUrl: null, region: "성수동" };

  it("항목 순서 · 장소 · 한마디를 피드 게시물 모양으로, 게시물 장소는 중복 없이", () => {
    const post = toPreviewPost({ items, content: "본문", split: true, visibility: "PUBLIC" }, me);
    expect(post.items).toEqual([
      { type: "photo", url: "/p/1.jpg", placeId: "cafe", caption: "라떼", mediaFileId: null },
      { type: "note", placeId: "food", text: "웨이팅 2시간" },
      { type: "photo", url: "/p/2.jpg", placeId: "cafe", caption: null, mediaFileId: null },
    ]);
    expect(post.places.map((p) => p.id)).toEqual(["cafe", "food"]);
    expect(post.photos.map((p) => p.url)).toEqual(["/p/1.jpg", "/p/2.jpg"]);
    expect(post.author).toBe(me);
  });

  it("[사진마다 한마디 쓰기]를 끄면 써 둔 한마디도 보이지 않음 (게시할 때처럼)", () => {
    const post = toPreviewPost({ items, content: "본문", split: false, visibility: "PUBLIC" }, me);
    expect(post.items.flatMap((i) => (i.type === "photo" ? [i.caption] : []))).toEqual([null, null]);
  });

  it("본문이 없으면 빈 문자열, 목록 미리보기 글은 첫 한마디 · 텍스트", () => {
    const post = toPreviewPost({ items, content: "  ", split: true, visibility: "PUBLIC" }, me);
    expect(post.content).toBe("");
    expect(post.previewText).toBe("라떼");
  });
});

describe("fromPost · uploadedIdsOf (#327 수정)", () => {
  const original = {
    id: "post-1",
    items: [
      { type: "photo", url: "https://s/a.jpg", placeId: "cafe", caption: "라떼", mediaFileId: 101 },
      { type: "note", placeId: "gone", text: "웨이팅" },
      { type: "photo", url: "https://s/b.jpg", placeId: null, caption: null, mediaFileId: 102 },
    ],
    places: [cafe],
    content: "본문",
    splitContent: true,
    visibility: "FOLLOWERS",
  } as unknown as Post;

  it("항목 순서 · 장소 · 한마디 · 본문 · 공개 범위를 초안으로, 볼 수 없게 된 장소는 빈 칸", () => {
    const draft = fromPost(original)!;
    expect(draft.items.map((i) => i.kind)).toEqual(["photo", "note", "photo"]);
    expect(draft.items[0]).toMatchObject({ place: cafe, caption: "라떼", photo: { url: "https://s/a.jpg", mediaFileId: 101 } });
    expect(draft.items[1]).toMatchObject({ place: null, text: "웨이팅" });
    expect(draft.items[2]).toMatchObject({ caption: "" });
    expect(draft).toMatchObject({ content: "본문", split: true, visibility: "FOLLOWERS" });
    // 사진 key = 항목 key (업로드 기억 · syncPhotos가 key로 찾음)
    for (const i of draft.items) if (i.kind === "photo") expect(i.photo.key).toBe(i.key);
  });

  it("원래 사진은 업로드 기억에 미리 넣어 다시 올리지 않음", () => {
    const draft = fromPost(original)!;
    expect([...uploadedIdsOf(draft.items).values()]).toEqual([101, 102]);
  });

  it("사진 id가 없는 사진이 있으면(남의 글 · 예전 응답) 수정할 수 없어 null", () => {
    const noId = { ...original, items: [{ type: "photo", url: "u", placeId: null, caption: null, mediaFileId: null }] } as unknown as Post;
    expect(fromPost(noId)).toBeNull();
  });
});

describe("hasDraftChanges (#335)", () => {
  const base = { items, content: "본문", split: true, visibility: "PUBLIC" as const };

  it("작성: 사진 · 텍스트 · 본문 중 하나라도 있으면 물어봄, 공백만 있으면 안 물어봄", () => {
    expect(hasDraftChanges(null, { ...base, items: [], content: "  " })).toBe(false);
    expect(hasDraftChanges(null, { ...base, items: [], content: "글" })).toBe(true);
    expect(hasDraftChanges(null, { ...base, content: "" })).toBe(true);
  });

  it("작성: 사진 선택 화면에서 [다음] 전에 고른 사진도 물어봄 (고르는 중인 사진을 syncPhotos로 반영)", () => {
    const picking = syncPhotos([], [photo("a")]);
    expect(hasDraftChanges(null, { ...base, items: picking, content: "" })).toBe(true);
    expect(hasDraftChanges(null, { ...base, items: syncPhotos([], []), content: "" })).toBe(false);
  });

  it("수정: 원래와 같으면 안 물어보고, 한마디 · 순서 · 본문 · 공개 범위 · 한마디 쓰기 중 하나라도 바뀌면 물어봄", () => {
    expect(hasDraftChanges(base, { ...base })).toBe(false);
    expect(hasDraftChanges(base, { ...base, items: updateItem(items, "1", { caption: "바꿈" }) })).toBe(true);
    expect(hasDraftChanges(base, { ...base, items: moveItem(items, 0, 1) })).toBe(true);
    expect(hasDraftChanges(base, { ...base, content: "본문!" })).toBe(true);
    expect(hasDraftChanges(base, { ...base, visibility: "PRIVATE" })).toBe(true);
    expect(hasDraftChanges(base, { ...base, split: false })).toBe(true);
  });
});
