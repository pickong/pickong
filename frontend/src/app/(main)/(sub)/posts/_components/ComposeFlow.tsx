"use client";

import { useRouter, useSearchParams } from "next/navigation";
import { useEffect, useRef, useState } from "react";
import { readImage, uploadPhoto } from "@/entities/media";
import { useCreatePost, useUpdatePost, type Post } from "@/entities/post";
import { usePlan } from "@/entities/plan";
import { FALLBACK_DEFAULT_VISIBILITY, useDefaultVisibility, useMe } from "@/entities/user";
import { routes } from "@/shared/config/routes";
import type { Visibility } from "@/shared/config/visibility";
import { prepareImage } from "@/shared/lib/image";
import { BottomSheet } from "@/shared/ui/BottomSheet";
import { Button } from "@/shared/ui/Button";
import { useToast } from "@/shared/ui/Toast";
import {
  applyPlaceToEmptyPhotos,
  fromPost,
  hasDraftChanges,
  moveItem,
  noteItem,
  photosOf,
  publishError as draftError,
  removeItem,
  syncPhotos,
  toItemInputs,
  toPreviewPost,
  uploadedIdsOf,
  updateItem,
  type DraftItem,
  type DraftPhoto,
} from "../_lib/draft";
import { publishError, shouldReuploadAfter } from "../_lib/publishError";
import { uploadPhotosInOrder } from "../_lib/uploadPhotos";
import { DoneStep } from "./DoneStep";
import { ItemsStep } from "./ItemsStep";
import { PublishBar } from "./PublishBar";
import { SelectStep } from "./SelectStep";
import { WriteFields } from "./WriteFields";

type Step = "select" | "items" | "done";

/** 사진 한 장: 1:1로 자른 사진(사진 선택에서 자름) → EXIF 제거 · 압축(prepareImage) → 업로드 · 확인 → mediaId */
async function uploadDraftPhoto(photo: DraftPhoto): Promise<number> {
  const source = photo.file ?? (await readImage(photo.url));
  return (await uploadPhoto(await prepareImage(source))).mediaId;
}

/**
 * 게시물 작성 (#308): 사진 선택 → 항목 정리 + 게시물 본문 · 공개 범위(한 화면, #650) → 게시 완료
 * 게시물은 사진 · 텍스트 항목을 순서대로 나열하고, 장소는 항목마다 붙이는 속성 (장소로 묶지 않음)
 *
 * editing이 있으면 수정 (#327): 원래 내용으로 채운 항목 정리부터 시작하고, 원래 사진은 다시 올리지 않고 사진 id로 보냄
 * 저장하면 게시물 화면으로 돌아가고, 나가면(뒤로가기) 게시물 화면으로
 */
export function ComposeFlow({ editing }: { editing?: Post } = {}) {
  // cacheComponents 때문에 화면을 나가도 state가 남아서, 새 이동(push, replace)이면 key가 바뀌어 새로 만들고 뒤로가기는 복원함 (#639)
  const { bfcacheId } = useRouter();
  return <ComposeFlowBody key={bfcacheId} editing={editing} />;
}

function ComposeFlowBody({ editing }: { editing?: Post }) {
  const params = useSearchParams();
  const fromPlan = params.get("fromPlan");
  const { data: plan } = usePlan(fromPlan ?? "");
  const visitedPlaces = fromPlan && plan ? plan.items.filter((i) => i.visited).map((i) => i.place) : [];

  // 수정이면 원래 내용 (사진 id가 없어 수정할 수 없는 게시물은 부르는 쪽이 먼저 막음)
  const [initial] = useState(() => (editing ? fromPost(editing) : null));
  const router = useRouter();
  const toast = useToast();
  // 나가면 갈 곳: 작성은 피드, 수정은 그 게시물
  const exitHref = editing ? routes.post(editing.id) : routes.feed();
  const [step, setStep] = useState<Step>(initial ? "items" : "select");
  // 사진 선택에서 뒤로 갈 곳: 처음 · 항목 정리에서 뒤로 왔으면 피드(작성 취소), [사진 추가·변경]으로 왔으면 항목 정리
  // 항목 수로만 정하면 항목 정리 ↔ 사진 선택을 뒤로가기로 계속 오가며 피드로 못 나감
  const [selectReturnsToItems, setSelectReturnsToItems] = useState(false);
  const [items, setItems] = useState<DraftItem[]>(initial?.items ?? []);
  // 본문 나누기: 켜면 사진마다 한마디 (게시물 본문은 선택)
  const [split, setSplit] = useState(initial?.split ?? false);
  const [content, setContent] = useState(initial?.content ?? "");
  // 본문을 한 번 건드린 뒤에만 안내를 보여 줌 (처음부터 빨간 글씨가 뜨지 않게)
  const [bodyTouched, setBodyTouched] = useState(false);
  // 새 게시물은 고르기 전까지 설정의 기본 공개 범위(#482)를 따르고, 수정은 원래 값으로 시작
  const defaults = useDefaultVisibility();
  const [chosenVisibility, setVisibility] = useState<Visibility | null>(initial?.visibility ?? null);
  // 불러오지 못했으면 비공개로 시작(비공개로 정해 둔 회원의 글이 일시적인 오류로 공개되지 않게)하고 안내함
  const defaultsFailed = chosenVisibility === null && defaults.isError;
  const visibility = chosenVisibility ?? defaults.data?.post ?? (defaultsFailed ? "PRIVATE" : FALLBACK_DEFAULT_VISIBILITY.post);
  // 기본값을 불러오는 중에는 게시하지 않음(비공개로 정해 둔 회원의 글이 잠깐 전체 공개로 올라가지 않게)
  const visibilityLoading = chosenVisibility === null && defaults.isPending;
  // 미리보기 작성자 = 나 (불러오기 전이면 빈 이름)
  const { data: me } = useMe();
  const [created, setCreated] = useState<Post | null>(null);
  const [uploading, setUploading] = useState(false);
  const [progress, setProgress] = useState<{ done: number; total: number } | null>(null);
  const [uploadError, setUploadError] = useState<unknown>(null);
  // 이미 올린 사진(key → mediaId). 일부만 실패하고 다시 누르면 나머지만 올림. 수정이면 원래 사진을 미리 넣어 다시 올리지 않음
  const uploaded = useRef(initial ? uploadedIdsOf(initial.items) : new Map<string, number>());
  const create = useCreatePost();
  const update = useUpdatePost(editing?.id ?? "");
  const save = editing ? update : create;

  // 나갈 때 확인 (#335): 바뀐 내용이 있으면 "그만둘까요?", 게시 · 수정이 끝났으면 묻지 않음
  const [leaving, setLeaving] = useState(false);
  const finished = useRef(false);
  // 사진 선택 화면에서 고르는 중인 사진 ([다음]을 누르기 전이라 items에 아직 없음). 화면을 떠나면 null
  const [picking, setPicking] = useState<DraftPhoto[] | null>(null);
  const draftItems = picking ? syncPhotos(items, picking) : items;
  const dirty = hasDraftChanges(initial, { items: draftItems, content, split, visibility });
  const requestExit = () => {
    if (dirty && !finished.current) setLeaving(true);
    else router.replace(exitHref);
  };
  // 새로고침 · 탭 닫기: 브라우저 기본 확인 창 (휴대폰 밀어서 뒤로가기는 막지 않음)
  useEffect(() => {
    if (!dirty) return;
    const warn = (e: BeforeUnloadEvent) => {
      if (finished.current) return;
      e.preventDefault();
      e.returnValue = "";
    };
    window.addEventListener("beforeunload", warn);
    return () => window.removeEventListener("beforeunload", warn);
  }, [dirty]);

  // 0. 글 확인 → 1. 사진 업로드(항목 순서대로) → 2. 게시물 작성(항목). 업로드 중 · 작성 중에는 버튼이 로딩이라 두 번 눌리지 않음
  // 글을 업로드보다 먼저 봐야 사진을 다 올린 뒤에 백엔드 400으로 실패하지 않음
  const publish = async () => {
    if (draftError(content, split, items)) return;
    setUploadError(null);
    setUploading(true);
    try {
      await uploadPhotosInOrder(photosOf(items), uploaded.current, uploadDraftPhoto, (done, total) =>
        setProgress({ done, total }),
      );
    } catch (error) {
      setUploadError(error);
      return;
    } finally {
      setUploading(false);
    }
    save.mutate(
      {
        // 본문 나누기를 켜고 비워 두면 게시물 본문 없이 보냄
        content: content.trim() ? content : null,
        visibility,
        splitContent: split,
        items: toItemInputs(items, uploaded.current, split),
      },
      {
        onSuccess: (post) => {
          uploaded.current.clear();
          finished.current = true;
          if (editing) {
            toast({ message: "게시물을 수정했어요" });
            router.replace(routes.post(editing.id));
            return;
          }
          setCreated(post);
          setStep("done");
        },
        // 사진 · 사진 연결 오류면 다음에 새로 올리게 기억을 비움 (같은 id로는 같은 오류만 반복됨)
        // 수정의 원래 사진은 파일이 없어 다시 올릴 수 없으므로 원래 사진 id는 남김
        onError: (error) => {
          if (shouldReuploadAfter(error)) uploaded.current = uploadedIdsOf(items);
        },
      },
    );
  };

  // 장소 검색의 최근 사용: 이 게시물의 다른 항목에 붙인 장소 + 일정의 방문 기록 장소
  const recentFor = (exceptKey: string) => {
    const used = items
      .map((item, i) => ({ item, order: i + 1 }))
      .filter(({ item }) => item.place && item.key !== exceptKey);
    const seen = new Set<string>();
    return [
      ...used
        .filter(({ item }) => !seen.has(item.place!.id) && seen.add(item.place!.id))
        .map(({ item, order }) => ({ place: item.place!, note: `${order}번째 항목에서 사용` })),
      ...visitedPlaces.filter((vp) => !seen.has(vp.id)).map((place) => ({ place, note: "방문 기록에서" })),
    ];
  };

  const renderStep = () => {
    switch (step) {
      case "select":
        return (
          <SelectStep
            initial={photosOf(items)}
            // [사진 추가·변경]으로 왔으면 항목 정리로, 아니면 나가기(바뀐 게 있으면 물어봄)
            onBack={
              selectReturnsToItems
                ? () => {
                    setPicking(null);
                    setStep("items");
                  }
                : requestExit
            }
            onChange={setPicking}
            onNext={(photos) => {
              setPicking(null);
              // 위치를 다시 맞춘 사진은 자른 사진이 바뀌었으므로, 앞서 올려 둔 것(일부만 실패한 게시)을 쓰지 않고 새로 올림
              const before = new Map(photosOf(items).map((p) => [p.key, p.url]));
              for (const p of photos) if (before.has(p.key) && before.get(p.key) !== p.url) uploaded.current.delete(p.key);
              setItems(syncPhotos(items, photos));
              setStep("items");
            }}
          />
        );
      case "items":
        return (
          <ItemsStep
            items={items}
            split={split}
            recent={recentFor}
            onSplit={setSplit}
            onChange={(key, patch) => setItems(updateItem(items, key, patch))}
            onMove={(from, to) => setItems(moveItem(items, from, to))}
            onRemove={(key) => setItems(removeItem(items, key))}
            onAddNote={() => setItems([...items, noteItem()])}
            onAddPhotos={() => {
              setSelectReturnsToItems(true);
              setStep("select");
            }}
            onApplyPlaceToEmpty={(place) => {
              // 장소 없는 사진에만 붙임 (이미 장소가 있는 사진은 덮어쓰지 않음) (#651)
              const r = applyPlaceToEmptyPhotos(items, place);
              setItems(r.items);
              toast({
                message: `${place.name} 장소를 사진 ${r.applied}장에 붙였어요${r.kept > 0 ? ` (이미 장소가 있는 ${r.kept}장은 그대로)` : ""}`,
              });
            }}
            onBack={() => {
              // 수정은 항목 정리부터 시작하므로 뒤로가기 = 게시물로 돌아감
              if (editing) {
                requestExit();
                return;
              }
              setSelectReturnsToItems(false);
              setStep("select");
            }}
            footer={
              <PublishBar
                preview={toPreviewPost(
                  { items, content, split, visibility },
                  {
                    id: me?.id ?? "me",
                    username: me?.username ?? "",
                    nickname: me?.nickname ?? "",
                    profileImageUrl: me?.profileImageUrl ?? null,
                    region: me?.region ?? "",
                  },
                )}
                invalid={draftError(content, split, items)}
                // 본문만 비어 있는 처음 상태는 숨기고, 항목 때문에 막힌 이유나 본문 나누기 안내는 바로 보여 줌
                showInvalid={bodyTouched || split || draftError("-", split, items) !== null}
                onPublish={publish}
                submitLabel={editing ? "수정 완료" : "게시하기"}
                publishing={uploading || save.isPending || visibilityLoading}
                progress={progress}
                error={uploadError ?? publishError(save.error)}
              />
            }
          >
            <WriteFields
              split={split}
              content={content}
              onContent={setContent}
              touched={bodyTouched}
              onTouch={() => setBodyTouched(true)}
              visibility={visibility}
              visibilityHint={defaultsFailed ? "기본 공개 범위를 불러오지 못해 비공개로 시작했어요" : undefined}
              onVisibility={setVisibility}
            />
          </ItemsStep>
        );
      case "done":
        return created ? <DoneStep post={created} /> : null;
    }
  };

  return (
    <>
      {renderStep()}
      <BottomSheet
        open={leaving}
        onClose={() => setLeaving(false)}
        title={editing ? "수정을 그만둘까요?" : "작성을 그만둘까요?"}
        description={editing ? "바꾼 내용은 저장되지 않아요." : "써 둔 내용은 사라져요."}
        footer={
          <div className="grid grid-cols-2 gap-2">
            <Button variant="outline" block onClick={() => setLeaving(false)}>
              계속 쓰기
            </Button>
            <Button
              variant="danger"
              block
              onClick={() => {
                finished.current = true;
                setLeaving(false);
                router.replace(exitHref);
              }}
            >
              그만두기
            </Button>
          </div>
        }
      >
        {null}
      </BottomSheet>
    </>
  );
}
