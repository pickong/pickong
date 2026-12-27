"use client";

import { useState } from "react";
import type { Post } from "@/entities/post";
import { errorMessage } from "@/shared/api/errors";
import { BottomSheet } from "@/shared/ui/BottomSheet";
import { Button } from "@/shared/ui/Button";
import { Notice } from "@/shared/ui/display";
import { BottomCta } from "@/shared/ui/layout";
import { PostCard } from "@/widgets/post-card";

/**
 * 게시 버튼 줄 (#650): [미리보기] [게시하기]
 * [미리보기](#324): 피드 카드 그대로 지금 내용을 보여 줌(읽기 전용). 거기서 바로 게시하거나 닫고 고침
 */
export function PublishBar({
  preview,
  invalid,
  showInvalid,
  onPublish,
  submitLabel = "게시하기",
  publishing,
  progress,
  error,
}: {
  /** 미리보기에 보여 줄 게시물 (작성 중인 내용을 피드 게시물 모양으로) */
  preview: Post;
  /** 게시할 수 없는 이유 (없으면 null) */
  invalid: string | null;
  /** 버튼 위에 이유를 보여 줄지 (본문만 비어 있는 처음 상태에서는 숨김) */
  showInvalid: boolean;
  onPublish: () => void;
  /** 게시 버튼 글자. 수정 화면은 "수정 완료" (#327) */
  submitLabel?: string;
  publishing: boolean;
  /** 사진 업로드 진행 (올리는 중일 때만) */
  progress: { done: number; total: number } | null;
  error: unknown;
}) {
  const [previewOpen, setPreviewOpen] = useState(false);

  return (
    <>
      <BottomCta>
        {/* 게시 실패 안내는 버튼 바로 위에 둠 (항목이 길어도 스크롤 없이 보임) */}
        {!!error && (
          <Notice tone="danger" className="mb-2">
            {errorMessage(error)}
            {/* 일부 사진만 올라갔으면 다시 누를 때 나머지만 올린다는 걸 알려 줌 */}
            {progress &&
              progress.done > 0 &&
              progress.done < progress.total &&
              ` (올린 사진 ${progress.done}장은 다시 올리지 않아요)`}
          </Notice>
        )}
        {invalid && showInvalid && (
          <p className="mb-2 text-center text-[12px] text-ink-faint">
            {invalid}
          </p>
        )}
        <div className="grid grid-cols-[auto_1fr] gap-2">
          <Button
            variant="outline"
            data-guide="post-preview"
            onClick={() => setPreviewOpen(true)}
            disabled={publishing}
          >
            미리보기
          </Button>
          <Button
            block
            data-guide="post-submit"
            onClick={onPublish}
            loading={publishing}
            disabled={!!invalid}
          >
            {publishing && progress && progress.done < progress.total
              ? `사진 올리는 중 ${progress.done + 1}/${progress.total}`
              : error
                ? "다시 시도"
                : submitLabel}
          </Button>
        </div>
      </BottomCta>
      <BottomSheet
        open={previewOpen}
        onClose={() => setPreviewOpen(false)}
        title="피드에서 이렇게 보여요"
        className="h-[92dvh]"
        footer={
          <div className="flex flex-col gap-2">
            {invalid && (
              <p className="text-center text-[12px] text-ink-faint">
                {invalid}
              </p>
            )}
            <div className="grid grid-cols-2 gap-2">
              <Button variant="outline" onClick={() => setPreviewOpen(false)}>
                수정 하기
              </Button>
              <Button
                disabled={!!invalid || publishing}
                onClick={() => {
                  setPreviewOpen(false);
                  onPublish();
                }}
              >
                {submitLabel}
              </Button>
            </div>
          </div>
        }
      >
        {previewOpen && <PostCard post={preview} preview />}
      </BottomSheet>
    </>
  );
}
