"use client";

import { useState } from "react";
import { errorMessage } from "@/shared/api/errors";
import { visibilityLabel, type Visibility } from "@/shared/config/visibility";
import { Notice } from "@/shared/ui/display";
import { Field, SelectTrigger, Textarea } from "@/shared/ui/form";
import { VisibilitySheet } from "@/shared/ui/VisibilitySheet";

/**
 * 게시물 본문 · 공개 범위 (#308, #650)
 * 항목 정리 화면 아래에 붙는 영역. 게시물 본문은 한마디 · 텍스트와 따로 저장되는 전체 설명글
 * 본문 나누기를 끄면 필수, 켜면 선택
 */
export function WriteFields({
  split,
  content,
  onContent,
  touched,
  onTouch,
  visibility,
  visibilityHint,
  onVisibility,
  progress,
  error,
}: {
  split: boolean;
  content: string;
  onContent: (v: string) => void;
  /** 본문을 한 번 건드렸는지 (처음부터 빨간 글씨가 뜨지 않게). 게시 버튼 줄의 안내와 함께 씀 */
  touched: boolean;
  onTouch: () => void;
  visibility: Visibility;
  /** 공개 범위 아래 안내 (기본 공개 범위를 불러오지 못했을 때) */
  visibilityHint?: string;
  onVisibility: (v: Visibility) => void;
  /** 사진 업로드 진행 (올리는 중일 때만) */
  progress: { done: number; total: number } | null;
  error: unknown;
}) {
  const [visibilityOpen, setVisibilityOpen] = useState(false);

  return (
    <>
      <div className="space-y-6 px-5 pt-2 pb-6">
        <Field
          label="게시물 본문"
          htmlFor="post-content"
          optional={split}
          hint={
            touched && !split && !content.trim()
              ? "본문을 입력해 주세요."
              : split
                ? "한마디를 썼다면 비워 둬도 돼요."
                : undefined
          }
        >
          <Textarea
            id="post-content"
            data-guide="post-body"
            value={content}
            onChange={(e) => onContent(e.target.value)}
            onBlur={onTouch}
            placeholder={
              "오늘 다녀온 이야기를 남겨 주세요.\n예: 주말엔 성수 한 바퀴, 커피부터 산책까지!"
            }
            className="min-h-36"
            maxLength={2000}
          />
        </Field>
        <Field label="공개 범위" htmlFor="post-vis" hint={visibilityHint}>
          <div data-guide="post-visibility">
            <SelectTrigger
              id="post-vis"
              value={visibilityLabel(visibility)}
              onClick={() => setVisibilityOpen(true)}
            />
          </div>
        </Field>
        {!!error && (
          <Notice tone="danger">
            {errorMessage(error)}
            {/* 일부 사진만 올라갔으면 다시 누를 때 나머지만 올린다는 걸 알려 줌 */}
            {progress &&
              progress.done > 0 &&
              progress.done < progress.total &&
              ` (올린 사진 ${progress.done}장은 다시 올리지 않아요)`}
          </Notice>
        )}
      </div>
      <VisibilitySheet
        open={visibilityOpen}
        value={visibility}
        onClose={() => setVisibilityOpen(false)}
        onChange={onVisibility}
      />
    </>
  );
}
