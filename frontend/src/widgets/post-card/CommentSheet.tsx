"use client";

import Link from "next/link";
import { type ReactNode, useState } from "react";
import {
  flattenComments,
  useAddComment,
  useComments,
  useCommentThread,
  useDeleteComment,
  useRecentReplies,
  useReplies,
  useUpdateComment,
  withRecentReplies,
  type CommentSort,
  type PostComment,
} from "@/entities/post";
import { useMe } from "@/entities/user";
import { ReportSheet } from "@/features/report-content";
import { ApiError, errorMessage } from "@/shared/api/errors";
import { routes } from "@/shared/config/routes";
import { formatRelative } from "@/shared/lib/date";
import { useLoadMore } from "@/shared/lib/useLoadMore";
import { ActionMenu } from "@/shared/ui/ActionMenu";
import { BottomSheet } from "@/shared/ui/BottomSheet";
import { Chip } from "@/shared/ui/controls";
import { Avatar, Skeleton, Spinner } from "@/shared/ui/display";

/** 답글 입력창에 넣는 @아이디. 탈퇴한 사용자(id 없음)는 넣지 않음 (#103) */
const mentionOf = (comment: PostComment) => (comment.author?.id ? `@${comment.author.username} ` : "");

/**
 * 댓글 시트: 댓글 · 답글 보기와 작성
 * 최상위 댓글은 20개씩 무한 스크롤, 답글은 접어 두고 "답글 N개 보기"를 누르면 불러옴 (#233)
 * count: 게시물의 댓글 수 (제목에 씀. 불러온 개수가 아니라 전체 수)
 * focusCommentId: 알림에서 바로 간 댓글 (#319). 그 댓글(답글이면 원래 댓글과 함께)을 목록 맨 위에 강조해서 보여 줌
 */
export function CommentSheet({
  postId,
  count,
  open,
  onClose,
  focusCommentId = null,
}: {
  postId: string;
  count?: number;
  open: boolean;
  onClose: () => void;
  focusCommentId?: string | null;
}) {
  // 기본은 오래된순 (입력창이 아래라 대화처럼 위 → 아래). 최신순은 칩으로 고름
  const [sort, setSort] = useState<CommentSort>("oldest");
  const query = useComments(postId, open, sort);
  const isPending = query.isPending;
  // 맨 아래가 보이면 다음 20개를 부름
  const loadMoreRef = useLoadMore(query);
  // 답글을 펼친 댓글 id. 답글을 쓰면 그 댓글을 펼쳐 방금 쓴 답글이 보이게 함
  const [expanded, setExpanded] = useState<Set<string>>(() => new Set());
  const setOpenReplies = (commentId: string, show: boolean) =>
    setExpanded((prev) => {
      const next = new Set(prev);
      if (show) next.add(commentId);
      else next.delete(commentId);
      return next;
    });
  const { data: me } = useMe();
  const add = useAddComment(postId);
  const [text, setText] = useState("");
  const [replyTo, setReplyTo] = useState<PostComment | null>(null);
  const focused = useCommentThread(postId, focusCommentId, open);
  const pinned = focusCommentId ? (focused.data ?? null) : null;

  // 시트를 열 때와 답글 대상을 정할 때 모두 입력창에 포커스하지 않음 (키보드가 올라와 댓글을 가리고 iOS에서 화면이 확대됨 #621, #634)

  // 불러온 페이지를 펼치고 같은 id는 한 번만 (방금 쓴 댓글을 맨 위에 넣어 둬서 원래 자리 페이지에서 또 올 수 있음)
  // 맨 위에 보여 주는 댓글은 아래 목록에서 뺌 (같은 댓글이 두 번 보이지 않게)
  const roots = flattenComments(query.data?.pages).filter((c) => c.id !== pinned?.comment.id);

  /** 답글 달기 클릭: @username 삽입 + 답글 대상 세팅 */
  const handleReply = (comment: PostComment) => {
    setText(mentionOf(comment));
    setReplyTo(comment);
  };

  const handleChange = (val: string) => {
    setText(val);
    // @username이 지워지면 답글 대상 해제
    if (replyTo && !val.startsWith(mentionOf(replyTo).trimEnd())) {
      setReplyTo(null);
    }
  };

  /** 취소: 답글 대상 해제 + 입력창 초기화 */
  const handleCancel = () => {
    setReplyTo(null);
    setText("");
  };

  /**
   * 최상위 댓글 하나와 답글. highlight: 알림에서 바로 간 댓글이면 강조.
   * pinnedReply: 알림에서 바로 간 답글. 답글을 펼치기 전에는 원래 댓글 바로 아래에 따로 보여 줌(펼치면 목록 안에 있음)
   */
  const renderThread = (c: PostComment, highlight = false, pinnedReply: PostComment | null = null) => (
    <>
      <Highlight on={highlight}>
        <CommentItem
          postId={postId}
          comment={c}
          isMine={me?.id === c.author?.id}
          onReply={() => handleReply(c)}
          onDelete={() => { if (replyTo?.id === c.id) setReplyTo(null); }}
        />
      </Highlight>
      {pinnedReply && !expanded.has(c.id) && (
        <div className="mt-3 pl-11">
          <Highlight on>
            <CommentItem
              postId={postId}
              comment={pinnedReply}
              isMine={me?.id === pinnedReply.author?.id}
              onReply={() => handleReply(pinnedReply)}
              onDelete={() => { if (replyTo?.id === pinnedReply.id) setReplyTo(null); }}
              small
            />
          </Highlight>
        </div>
      )}
      {c.replyCount > 0 && (
        <Replies
          postId={postId}
          parent={c}
          open={expanded.has(c.id)}
          onToggle={(show) => setOpenReplies(c.id, show)}
          meId={me?.id}
          onReply={handleReply}
          onDelete={(r) => { if (replyTo?.id === r.id) setReplyTo(null); }}
        />
      )}
    </>
  );

  const submit = (e: React.FormEvent) => {
    e.preventDefault();
    if (!text.trim()) return;
    const parentId = replyTo?.parentId ?? replyTo?.id ?? null;
    add.mutate(
      { content: text.trim(), parentId },
      {
        onSuccess: () => {
          setText("");
          setReplyTo(null);
          if (parentId) setOpenReplies(parentId, true);
        },
      },
    );
  };

  return (
    <BottomSheet
      open={open}
      onClose={onClose}
      title={count != null ? `댓글 ${count}` : "댓글"}
      className="h-[80dvh]"
      footer={
        <form onSubmit={submit} className="space-y-2">
          {replyTo && (
            <div className="flex items-center justify-between text-[12px] text-ink-sub">
              <span>{replyTo.author?.username}님에게 답글 남기는 중</span>
              <button type="button" onClick={handleCancel} className="font-bold">취소</button>
            </div>
          )}
          <div className="flex items-center gap-2">
            <input
              value={text}
              onChange={(e) => handleChange(e.target.value)}
              placeholder={replyTo ? "답글 달기" : "댓글 달기"}
              aria-label="댓글 입력"
              className="h-11 flex-1 rounded-full bg-soft px-4 text-[14px] outline-none placeholder:text-ink-faint focus:ring-2 focus:ring-primary-deep/30"
              maxLength={300}
            />
            <button
              type="submit"
              disabled={!text.trim() || add.isPending}
              className="h-11 shrink-0 px-2 text-[14px] font-bold text-primary-deep disabled:text-ink-faint"
            >
              게시
            </button>
          </div>
          {add.isError && <p className="text-[12px] text-danger">{errorMessage(add.error)}</p>}
        </form>
      }
    >
      {/* 정렬: 오래된순(기본) | 최신순. 정렬마다 캐시가 따로라 바꿔도 앞의 목록이 남아 있음 */}
      <div className="flex gap-1.5 pb-3" role="group" aria-label="댓글 정렬">
        <Chip selected={sort === "oldest"} onClick={() => setSort("oldest")}>
          오래된순
        </Chip>
        <Chip selected={sort === "newest"} onClick={() => setSort("newest")}>
          최신순
        </Chip>
      </div>
      {/* 알림에서 바로 간 댓글 (#319): 목록 맨 위에 강조. 지워졌거나 볼 수 없으면 안내만 */}
      {focusCommentId &&
        (focused.isPending ? (
          <Skeleton className="mb-5 h-12" />
        ) : focused.isError ? (
          <p className="mb-5 rounded-lg bg-fill px-3 py-2.5 text-[12px] text-ink-sub">알림의 댓글이 지워졌거나 볼 수 없어요.</p>
        ) : pinned ? (
          <div className="mb-5 border-b border-line pb-5">{renderThread(pinned.comment, !pinned.reply, pinned.reply)}</div>
        ) : null)}
      {isPending ? (
        <div className="space-y-4">
          <Skeleton className="h-12" />
          <Skeleton className="h-12" />
        </div>
      ) : roots.length === 0 && !pinned ? (
        <p className="py-10 text-center text-[13px] text-ink-sub">첫 댓글을 남겨 보세요.</p>
      ) : (
        <ul className="space-y-5">
          {roots.map((c) => (
            <li key={c.id}>{renderThread(c)}</li>
          ))}
        </ul>
      )}
      {/* 맨 아래가 보이면 다음 페이지를 부름 */}
      {query.hasNextPage && (
        <div ref={loadMoreRef} className="flex justify-center py-6">
          {query.isFetchingNextPage && <Spinner />}
        </div>
      )}
    </BottomSheet>
  );
}

/**
 * 한 댓글의 답글 (#233)
 * 접혀 있으면 "답글 N개 보기", 펼치면 그때 불러옴. 20개씩이라 더 있으면 "답글 더 보기"
 */
function Replies({
  postId,
  parent,
  open,
  onToggle,
  meId,
  onReply,
  onDelete,
}: {
  postId: string;
  parent: PostComment;
  open: boolean;
  onToggle: (show: boolean) => void;
  meId?: string;
  onReply: (comment: PostComment) => void;
  onDelete: (comment: PostComment) => void;
}) {
  // 펼쳤을 때만 요청함 (댓글마다 답글 요청이 나가지 않게)
  const query = useReplies(postId, parent.id, open);
  // 방금 쓴 답글은 불러온 답글 뒤에 따로 붙임 (#304 리뷰: 앞 페이지만 불러왔어도 바로 보이고, 더 불러와도 순서가 안 섞임)
  const recent = useRecentReplies(postId, parent.id);
  const replies = withRecentReplies(flattenComments(query.data?.pages), flattenComments(recent.data?.pages));

  if (!open) {
    return (
      <button type="button" onClick={() => onToggle(true)} className="mt-2 pl-11 text-[12px] font-bold text-ink-sub">
        ── 답글 {parent.replyCount}개 보기
      </button>
    );
  }

  return (
    <div className="mt-3 pl-11">
      {query.isPending ? (
        <Spinner />
      ) : query.isError ? (
        <button type="button" onClick={() => query.refetch()} className="text-[12px] font-bold text-danger">
          답글을 불러오지 못했어요 · 다시 시도
        </button>
      ) : (
        <ul className="space-y-3">
          {replies.map((r) => (
            <li key={r.id}>
              <CommentItem
                postId={postId}
                comment={r}
                isMine={meId === r.author?.id}
                onReply={() => onReply(r)}
                onDelete={() => onDelete(r)}
                small
              />
            </li>
          ))}
        </ul>
      )}
      <div className="mt-2 flex gap-3 text-[12px] font-bold text-ink-sub">
        {query.hasNextPage && (
          <button type="button" disabled={query.isFetchingNextPage} onClick={() => query.fetchNextPage()}>
            {query.isFetchingNextPage ? "불러오는 중" : "답글 더 보기"}
          </button>
        )}
        <button type="button" onClick={() => onToggle(false)}>
          답글 숨기기
        </button>
      </div>
    </div>
  );
}

/** 알림에서 바로 간 댓글 강조 */
function Highlight({ on, children }: { on: boolean; children: ReactNode }) {
  return on ? <div className="-mx-2 rounded-lg bg-soft px-2 py-2">{children}</div> : <>{children}</>;
}

/**
 * 댓글 본문에서 @username 패턴을 찾아 프로필 링크로 변환.
 * 예) "@민수 반가워요!" → <Link href="/users/민수">@민수</Link> 반가워요!
 */
function renderContent(content: string): ReactNode {
  const parts = content.split(/(@\S+)/);
  return parts.map((part, i) => {
    if (/^@\S+$/.test(part)) {
      const username = part.slice(1);
      return (
        <Link key={i} href={routes.user(username)} className="font-semibold text-primary-deep">
          {part}
        </Link>
      );
    }
    return part;
  });
}

function CommentItem({
  postId,
  comment,
  isMine,
  onReply,
  onDelete,
  small,
}: {
  postId: string;
  comment: PostComment;
  isMine: boolean;
  onReply: () => void;
  onDelete: () => void;
  small?: boolean;
}) {
  const [editing, setEditing] = useState(false);
  const [editText, setEditText] = useState(comment.content ?? "");
  const [confirmDelete, setConfirmDelete] = useState(false);
  const [reporting, setReporting] = useState(false);
  const update = useUpdateComment(postId);
  const remove = useDeleteComment(postId);

  // 수정 모드를 시작해도 textarea에 포커스하지 않음 (키보드가 올라와 화면을 가림 #634)

  const handleEditSave = () => {
    if (!editText.trim() || editText.trim() === comment.content) {
      setEditing(false);
      return;
    }
    update.mutate(
      { commentId: comment.id, content: editText.trim() },
      {
        onSuccess: () => setEditing(false),
        onError: (error: unknown) => {
          // 이미 삭제된 댓글이면 편집 모드 종료
          if (error instanceof ApiError && error.isNotFound) setEditing(false);
        },
      },
    );
  };

  // ⋯ 메뉴의 '삭제' → 이름 옆에 "삭제할까요? 확인 · 취소" → 확인하면 삭제. onDelete는 삭제 성공 후 호출 (실패 시 replyTo가 풀리지 않음)
  const handleDeleteConfirm = () => remove.mutate(comment, { onSuccess: onDelete });

  // ⋯ 메뉴: 내 댓글은 수정 · 삭제, 남의 댓글은 신고. 삭제된 댓글 · 수정 중 · 삭제 확인 중에는 메뉴 없음
  // 숨긴 댓글(#233)은 내 것만 삭제할 수 있고, 남의 것은 메뉴 없음
  const menuItems = isMine
    ? [
        ...(comment.hidden ? [] : [{ label: "수정", onSelect: () => { setEditText(comment.content ?? ""); setEditing(true); } }]),
        { label: "삭제", danger: true, onSelect: () => setConfirmDelete(true) },
      ]
    : [{ label: "신고", danger: true, onSelect: () => setReporting(true) }];

  // 남이 숨긴 댓글: 작성자와 내용 없이 자리만 남김
  const { author } = comment;
  if (!author) {
    return (
      <div className="flex gap-3">
        <div className={`${small ? "size-7" : "size-8"} shrink-0 rounded-full bg-soft`} />
        <p className="min-w-0 flex-1 self-center text-[14px] text-ink-faint italic">숨김 처리된 댓글입니다</p>
      </div>
    );
  }

  const avatar = <Avatar src={author.profileImageUrl} name={author.username} size={small ? 28 : 32} />;

  return (
    <div className="flex gap-3">
      {/* 탈퇴한 사용자는 id가 없고 갈 프로필도 없음 (#103) */}
      {author.id ? <Link href={routes.user(author.username)}>{avatar}</Link> : <div className="self-start">{avatar}</div>}
      <div className="min-w-0 flex-1">
        <div className="flex items-center justify-between">
          <div className="text-[13px]">
            <span className="font-bold">{author.username}</span>
            <span className="ml-1.5 text-[11px] text-ink-faint">{formatRelative(comment.createdAt)}</span>
            {comment.hidden && <span className="ml-1.5 text-[11px] font-bold text-danger">숨김 처리됨</span>}
          </div>
          {!editing && !comment.deleted && (!comment.hidden || isMine) &&
            (confirmDelete ? (
              <div className="flex items-center gap-2 text-[12px]">
                <span className="text-ink-sub">삭제할까요?</span>
                <button type="button" onClick={handleDeleteConfirm} disabled={remove.isPending} className="font-bold text-danger">
                  확인
                </button>
                <button type="button" onClick={() => setConfirmDelete(false)} className="text-ink-faint">
                  취소
                </button>
              </div>
            ) : (
              <ActionMenu items={menuItems} label="댓글 메뉴" className="-my-2 -mr-2" />
            ))}
        </div>

        {comment.deleted ? (
          // 소프트 삭제된 댓글 — 대댓글이 남아있어 목록에 보이는 상태
          <p className="mt-0.5 text-[14px] text-ink-faint italic">삭제된 댓글입니다</p>
        ) : editing ? (
          <div className="mt-1 space-y-1">
            <textarea
              value={editText}
              onChange={(e) => setEditText(e.target.value)}
              rows={2}
              maxLength={300}
              className="w-full resize-none rounded-lg bg-soft px-3 py-2 text-[14px] outline-none focus:ring-2 focus:ring-primary-deep/30"
            />
            <div className="flex gap-2 justify-end text-[12px]">
              <button type="button" onClick={() => setEditing(false)} className="text-ink-sub">취소</button>
              <button
                type="button"
                onClick={handleEditSave}
                disabled={update.isPending}
                className="font-bold text-primary-deep disabled:text-ink-faint"
              >
                저장
              </button>
            </div>
            {update.isError && <p className="text-[12px] text-danger">{errorMessage(update.error)}</p>}
          </div>
        ) : (
          <p className="mt-0.5 text-[14px] leading-relaxed whitespace-pre-line">{renderContent(comment.content ?? "")}</p>
        )}

        {!editing && !comment.deleted && !comment.hidden && (
          <button type="button" onClick={onReply} className="mt-1 text-[12px] font-medium text-ink-sub">
            답글 달기
          </button>
        )}
        {remove.isError && <p className="mt-1 text-[12px] text-danger">{errorMessage(remove.error)}</p>}
      </div>
      {!isMine && !comment.hidden && <ReportSheet target={{ type: "COMMENT", id: comment.id }} open={reporting} onClose={() => setReporting(false)} />}
    </div>
  );
}
