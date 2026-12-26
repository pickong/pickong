"use client";

import {
  ChevronDown,
  ChevronUp,
  Copy,
  ImagePlus,
  MapPin,
  StickyNote,
  Trash2,
  X,
} from "lucide-react";
import { useState, type ReactNode } from "react";
import type { Place } from "@/entities/place";
import { cn } from "@/shared/lib/cn";
import { BottomSheet } from "@/shared/ui/BottomSheet";
import { Button } from "@/shared/ui/Button";
import { Photo } from "@/shared/ui/display";
import { Textarea } from "@/shared/ui/form";
import { Screen, TopBar } from "@/shared/ui/layout";
import {
  countOf,
  hasCaptions,
  MAX_ITEM_TEXT,
  MAX_NOTES,
  photosWithoutPlace,
  previousCaption,
  sessionPlaces,
  type DraftItem,
} from "../_lib/draft";
import { PlacePickerSheet } from "./PlacePickerSheet";

/** 장소 고르는 시트를 항목이 아니라 "장소 없는 사진 전체"용으로 열었다는 표시 (항목 key와 겹치지 않는 값) */
const PICK_FOR_EMPTY = "__empty-photos__";

/**
 * 항목 편집 (#308): 사진 · 텍스트를 순서대로 보여 주고, 항목마다 장소(0~1개)와 글을 붙임
 * - 사진: 장소 + 한마디(본문 나누기를 켰을 때만, 비어도 됨)
 * - 텍스트: 사진 자리에 보이는 글(필수) + 장소. 본문 나누기와 상관없이 씀
 * - 같은 장소 · 한마디를 반복해 쓰는 불편은 [이전 장소] 드롭다운(이 게시물의 다른 항목 장소만) · [이전 한마디 가져오기](글자만 복사)로 해결
 * - 본문 · 공개 범위는 children, 게시 버튼 줄은 footer로 받아 한 화면에 보여 줌 (#650)
 */
export function ItemsStep({
  items,
  split,
  recent,
  onSplit,
  onChange,
  onMove,
  onRemove,
  onAddNote,
  onAddPhotos,
  onApplyPlaceToEmpty,
  onBack,
  children,
  footer,
}: {
  items: DraftItem[];
  /** 본문 나누기: 켜면 사진마다 한마디를 씀 */
  split: boolean;
  recent: (exceptKey: string) => { place: Place; note: string }[];
  onSplit: (on: boolean) => void;
  onChange: (
    key: string,
    patch: Partial<{ place: Place | null; caption: string; text: string }>,
  ) => void;
  onMove: (from: number, to: number) => void;
  onRemove: (key: string) => void;
  onAddNote: () => void;
  onAddPhotos: () => void;
  /** 장소가 없는 사진에만 같은 장소를 붙임 (#651) */
  onApplyPlaceToEmpty: (place: Place) => void;
  onBack: () => void;
  /** 항목 아래에 붙는 영역 (게시물 본문, 공개 범위) */
  children?: ReactNode;
  /** 화면 아래 고정 영역 (게시 버튼 줄) */
  footer?: ReactNode;
}) {
  // 장소를 고르는 항목 key (시트가 열린 동안). PICK_FOR_EMPTY면 장소 없는 사진 전체에 붙일 장소를 고르는 중 (#651)
  const [picking, setPicking] = useState<string | null>(null);
  const pickingForEmpty = picking === PICK_FOR_EMPTY;
  const emptyPhotos = photosWithoutPlace(items);
  // 써 둔 한마디가 있는데 [사진마다 한마디 쓰기]를 끄려 하면 먼저 물어봄 (말없이 숨기지 않게)
  const [confirmOff, setConfirmOff] = useState(false);
  const toggleSplit = (on: boolean) => {
    if (!on && hasCaptions(items)) setConfirmOff(true);
    else onSplit(on);
  };
  const photoCount = countOf(items, "photo");
  const emptyPlaceHint =
    photoCount === 0
      ? "사진이 있어야 쓸 수 있어요."
      : emptyPhotos === 0
        ? "모든 사진에 이미 장소가 있어요."
        : `장소가 없는 사진 ${emptyPhotos}장에 같은 장소를 붙여요. 이미 있는 장소는 그대로예요.`;
  const noteCount = countOf(items, "note");

  return (
    <Screen>
      <TopBar title="게시물 작성" onBack={onBack} />
      <div className="px-5 pt-1">
        <label data-guide="item-caption" className="flex cursor-pointer items-start gap-2.5 rounded-card bg-soft px-4 py-3">
          <input
            type="checkbox"
            checked={split}
            onChange={(e) => toggleSplit(e.target.checked)}
            className="mt-0.5 size-4 accent-primary-deep"
          />
          <span>
            <span className="block text-[14px] font-bold">
              사진마다 한마디 쓰기
            </span>
            <span className="block text-[12px] text-ink-sub">
              {split
                ? "사진마다 한마디를 따로 쓸 수 있어요. 비워 둬도 돼요."
                : "지금은 게시물 본문 하나만 써요."}
            </span>
          </span>
        </label>
      </div>

      <div className="px-5 pt-2">
        <label
          data-guide="place-for-empty"
          className={cn(
            "flex items-start gap-2.5 rounded-card bg-soft px-4 py-3",
            emptyPhotos === 0 ? "opacity-60" : "cursor-pointer",
          )}
        >
          <input
            type="checkbox"
            checked={pickingForEmpty}
            disabled={emptyPhotos === 0}
            onChange={(e) => e.target.checked && setPicking(PICK_FOR_EMPTY)}
            className="mt-0.5 size-4 accent-primary-deep"
          />
          <span>
            <span className="block text-[14px] font-bold">장소 없는 사진에 같은 장소 붙이기</span>
            <span className="block text-[12px] text-ink-sub">{emptyPlaceHint}</span>
          </span>
        </label>
      </div>

      {items.length === 0 ? (
        <p className="px-5 pt-8 text-center text-[13px] text-ink-sub">
          아직 사진이나 텍스트가 없어요.
          <br />
          글만 올려도 되고, 아래에서 추가할 수도 있어요.
        </p>
      ) : (
        <ol className="space-y-3 px-5 pt-4">
          {items.map((item, i) => {
            // 이 게시물의 다른 항목에 붙인 장소 (작성 중인 메모리에서만, 예전 게시물 장소는 넣지 않음)
            const prevPlaces = sessionPlaces(items, i);
            const prevCaption =
              item.kind === "photo" ? previousCaption(items, i) : null;
            return (
              <li
                key={item.key}
                className="rounded-card border border-line p-3"
              >
                <div className="flex gap-3">
                  {/* 사진 또는 텍스트 미리보기 */}
                  {item.kind === "photo" ? (
                    // 썸네일을 누르면 사진 선택으로 (사진 추가·변경과 같음)
                    <button
                      type="button"
                      onClick={onAddPhotos}
                      aria-label={`${i + 1}번째 사진 바꾸기`}
                      className="relative size-20 shrink-0 overflow-hidden rounded-lg bg-fill"
                    >
                      <Photo
                        src={item.photo.url}
                        alt={`${i + 1}번째 항목 사진`}
                        sizes="80px"
                      />
                    </button>
                  ) : (
                    <div className="flex size-20 shrink-0 items-center justify-center rounded-lg bg-warning-soft">
                      <StickyNote size={24} className="text-warning" />
                    </div>
                  )}
                  <div className="min-w-0 flex-1">
                    <div className="flex items-center justify-between">
                      <span className="text-[12px] font-bold text-ink-sub">
                        {i + 1}. {item.kind === "photo" ? "사진" : "텍스트"}
                      </span>
                      <div className="flex">
                        <button
                          type="button"
                          aria-label="위로"
                          disabled={i === 0}
                          onClick={() => onMove(i, i - 1)}
                          className="flex size-8 items-center justify-center text-ink-faint disabled:opacity-30"
                        >
                          <ChevronUp size={18} />
                        </button>
                        <button
                          type="button"
                          aria-label="아래로"
                          disabled={i === items.length - 1}
                          onClick={() => onMove(i, i + 1)}
                          className="flex size-8 items-center justify-center text-ink-faint disabled:opacity-30"
                        >
                          <ChevronDown size={18} />
                        </button>
                        <button
                          type="button"
                          aria-label="빼기"
                          onClick={() => onRemove(item.key)}
                          className="flex size-8 items-center justify-center text-ink-faint"
                        >
                          <Trash2 size={16} />
                        </button>
                      </div>
                    </div>

                    {/* 장소 (0~1개) */}
                    {item.place ? (
                      <div className="mt-1 flex items-center gap-1 rounded-lg bg-soft px-2 py-1.5">
                        <MapPin
                          size={14}
                          className="shrink-0 text-primary-deep"
                        />
                        <button
                          type="button"
                          onClick={() => setPicking(item.key)}
                          className="min-w-0 flex-1 truncate text-left text-[13px] font-bold"
                        >
                          {item.place.name}
                        </button>
                        <button
                          type="button"
                          aria-label="장소 빼기"
                          onClick={() => onChange(item.key, { place: null })}
                          className="flex size-7 items-center justify-center text-ink-faint"
                        >
                          <X size={14} />
                        </button>
                      </div>
                    ) : (
                      <div className="mt-1 flex flex-wrap gap-1.5">
                        <button
                          type="button"
                          data-guide="pick-place"
                          onClick={() => setPicking(item.key)}
                          className="flex h-8 items-center gap-1 rounded-full border border-line px-3 text-[12px] font-bold text-primary-deep"
                        >
                          <MapPin size={13} /> 장소 고르기
                        </button>
                        {prevPlaces.length > 0 && (
                          // [이전 장소] 드롭다운: 휴대폰에서도 익숙한 기본 선택창. 고르면 바로 붙이고 다시 '이전 장소'로 돌아감
                          <label className="relative flex h-8 max-w-full items-center gap-1 rounded-full bg-fill px-3 text-[12px] text-ink-sub">
                            <Copy size={12} className="shrink-0" />
                            <span className="truncate">이전 장소 ({prevPlaces.length})</span>
                            <ChevronDown size={12} className="shrink-0" />
                            <select
                              aria-label={`${i + 1}번째 항목에 이 게시물의 이전 장소 붙이기`}
                              value=""
                              onChange={(e) => {
                                const picked = prevPlaces.find((p) => p.id === e.target.value);
                                if (picked) onChange(item.key, { place: picked });
                              }}
                              className="absolute inset-0 cursor-pointer opacity-0"
                            >
                              <option value="" disabled>
                                이전 장소 고르기
                              </option>
                              {prevPlaces.map((p) => (
                                <option key={p.id} value={p.id}>
                                  {p.name}
                                </option>
                              ))}
                            </select>
                          </label>
                        )}
                      </div>
                    )}
                  </div>
                </div>

                {/* 글: 텍스트는 항상(필수), 사진은 본문 나누기를 켰을 때만 */}
                {item.kind === "note" && (
                  <Textarea
                    aria-label={`${i + 1}번째 텍스트 내용`}
                    value={item.text}
                    onChange={(e) =>
                      onChange(item.key, { text: e.target.value })
                    }
                    placeholder="사진 대신 보일 글을 써 주세요. (필수)"
                    className="mt-2 min-h-20 bg-warning-soft/40"
                    maxLength={MAX_ITEM_TEXT}
                  />
                )}
                {item.kind === "photo" && split && (
                  <div className="mt-2">
                    <Textarea
                      aria-label={`${i + 1}번째 한마디`}
                      value={item.caption}
                      onChange={(e) =>
                        onChange(item.key, { caption: e.target.value })
                      }
                      placeholder={"한마디 (선택)\n예: 창가 자리 햇살 최고, 라떼는 꼭 드세요"}
                      className="min-h-16"
                      maxLength={MAX_ITEM_TEXT}
                    />
                    {prevCaption && (
                      <button
                        type="button"
                        onClick={() =>
                          onChange(item.key, { caption: prevCaption })
                        }
                        className="mt-1 flex h-8 items-center gap-1 text-[12px] font-bold text-primary-deep"
                      >
                        <Copy size={12} /> 이전 한마디 가져오기
                      </button>
                    )}
                  </div>
                )}
              </li>
            );
          })}
        </ol>
      )}

      <div className="grid grid-cols-2 gap-2 px-5 pt-4 pb-4">
        <Button
          variant="outline"
          size="md"
          icon={<ImagePlus size={16} />}
          onClick={onAddPhotos}
        >
          사진 추가·변경
        </Button>
        <Button
          variant="outline"
          size="md"
          icon={<StickyNote size={16} />}
          disabled={noteCount >= MAX_NOTES}
          data-guide="add-text"
          onClick={onAddNote}
        >
          텍스트 추가
        </Button>
        <p className={cn("col-span-2 text-[12px] text-ink-faint")}>
          사진 {photoCount}/10장 · 텍스트 {noteCount}/{MAX_NOTES}개.
          텍스트는 사진 대신 글이 보이는 칸이에요.
        </p>
      </div>

      {children}
      {footer}

      <BottomSheet
        open={confirmOff}
        onClose={() => setConfirmOff(false)}
        title="한마디 쓰기를 끌까요?"
        description="써 둔 한마디는 화면에서 숨겨지고 게시할 때 올라가지 않아요. 다시 켜면 그대로 돌아와요."
        footer={
          <div className="flex flex-col gap-2">
            <Button
              block
              onClick={() => {
                setConfirmOff(false);
                onSplit(false);
              }}
            >
              끄기
            </Button>
            <Button variant="outline" block onClick={() => setConfirmOff(false)}>
              취소
            </Button>
          </div>
        }
      >
        {null}
      </BottomSheet>

      <PlacePickerSheet
        open={picking !== null}
        title={
          pickingForEmpty
            ? `장소 없는 사진 ${emptyPhotos}장에 붙일 장소`
            : picking
              ? `${items.findIndex((i) => i.key === picking) + 1}번째 항목 장소`
              : "장소"
        }
        recent={picking ? recent(picking) : []}
        onSelect={(place) => {
          if (pickingForEmpty) onApplyPlaceToEmpty(place);
          else if (picking) onChange(picking, { place });
          setPicking(null);
        }}
        onClose={() => setPicking(null)}
      />
    </Screen>
  );
}
