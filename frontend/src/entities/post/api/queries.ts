import { keepPreviousData, useInfiniteQuery, useMutation, useQuery, useQueryClient, type InfiniteData, type QueryClient } from "@tanstack/react-query";
import { boundsQueryView, isPlaceBoundsQueryAllowed, placeBoundsCacheKey, quantizePlaceBounds, type PlaceCategory } from "@/entities/place";
import type { LatLngBounds } from "@/shared/lib/geo";
import type { FeedPlace, Post, PostComment } from "../model";
import {
  appendComment,
  changeReplyCount,
  deleteFromPages,
  mapComments,
  prependComment,
  type CommentPage,
} from "../commentUtils";
import { withoutPost } from "../postCache";
import { postApi, type CommentSort, type FeedTab } from "./postApi";

export const postKeys = {
  all: ["posts"] as const,
  feed: (tab: FeedTab, region?: string) => [...postKeys.all, "feed", tab, region ?? ""] as const,
  feedPlaces: (tab: FeedTab, region?: string) => [...postKeys.all, "feed-places", tab, region ?? ""] as const,
  feedPlacesInBounds: (boundsKey: string, category: PlaceCategory | "ALL") =>
    [...postKeys.all, "feed-places-in-bounds", boundsKey, category] as const,
  detail: (id: string) => [...postKeys.all, "detail", id] as const,
  byUser: (username: string) => [...postKeys.all, "user", username] as const,
  bookmarked: () => [...postKeys.all, "bookmarked"] as const,
  placesByUser: (username: string) => [...postKeys.all, "user-places", username] as const,
  /** 정렬을 빼면 그 게시물의 모든 댓글 캐시(정렬별 최상위 댓글 + 답글)를 가리킴 (작성 · 수정 · 삭제 후 함께 고칠 때) */
  comments: (id: string, sort?: CommentSort) =>
    sort ? ([...postKeys.all, "comments", id, sort] as const) : ([...postKeys.all, "comments", id] as const),
  /** 한 댓글의 답글 (#233). comments(id) 아래라 게시물 댓글 캐시와 함께 고쳐짐 */
  replies: (id: string, commentId: string) => [...postKeys.all, "comments", id, "replies", commentId] as const,
  /** 방금 쓴 답글 (#304 리뷰). 서버 답글 목록과 따로 두고 화면에서 맨 뒤에 붙임. 서버에서 불러오지 않는 캐시 */
  recentReplies: (id: string, commentId: string) => [...postKeys.replies(id, commentId), "recent"] as const,
  /**
   * 알림에서 바로 간 댓글 하나 (#319). 모양이 달라 comments(id) 밖에 두고, 댓글을 쓰거나 고치거나 지우면 다시 불러옴.
   * commentId를 빼면 그 게시물의 것 모두
   */
  commentThread: (id: string, commentId?: string) =>
    commentId ? ([...postKeys.all, "comment-thread", id, commentId] as const) : ([...postKeys.all, "comment-thread", id] as const),
};

/** 캐시 키가 답글 목록이면 그 부모 댓글 id, 최상위 댓글 목록이면 null */
const replyParentOf = (key: readonly unknown[]): string | null => (key[3] === "replies" ? (key[4] as string) : null);

export const useFeed = (tab: FeedTab, region?: string) =>
  useInfiniteQuery({
    queryKey: postKeys.feed(tab, region),
    // pageParam: 이전 페이지의 nextCursor. 첫 요청은 undefined
    queryFn: ({ pageParam }) => postApi.feed(tab, pageParam, region),
    initialPageParam: undefined as string | undefined,
    // 마지막 페이지의 nextCursor가 null이면 undefined 반환 → 더 이상 fetchNextPage 안 함
    getNextPageParam: (lastPage) => lastPage.nextCursor ?? undefined,
  });
/** 피드 지도의 장소: 피드 탭과 같은 기준의 게시물에 연결된 장소 */
export const useFeedPlaces = (tab: FeedTab, region?: string) =>
  useQuery({ queryKey: postKeys.feedPlaces(tab, region), queryFn: () => postApi.feedPlaces(tab, region) });
const NO_FEED_PLACES: FeedPlace[] = [];

/**
 * 지도 범위 게시물 장소 (#300). bounds가 null이거나 너무 넓으면 조회하지 않고 빈 목록입니다(장소 지도 조회와 같은 범위 · 캐시 규칙).
 * 화면을 조금 움직여도 같은 캐시를 쓰도록 범위를 양자화합니다.
 */
export function useFeedPlacesInBounds(bounds: LatLngBounds | null, category: PlaceCategory | "ALL" = "ALL") {
  const allowed = !!bounds && isPlaceBoundsQueryAllowed(bounds);
  const quantized = allowed && bounds ? quantizePlaceBounds(bounds) : null;
  const key = quantized ? placeBoundsCacheKey(quantized) : "none";
  const result = useQuery({
    queryKey: postKeys.feedPlacesInBounds(key, category),
    queryFn: ({ signal }) => postApi.feedPlacesInBounds(quantized!, category === "ALL" ? null : category, signal),
    enabled: !!quantized,
    placeholderData: keepPreviousData,
    staleTime: 60_000,
    refetchOnWindowFocus: true,
  });
  // 광역 · 꺼진 구간에서는 이전 동네 핀을 그대로 두지 않습니다.
  return boundsQueryView(result, !!quantized, NO_FEED_PLACES);
}

export const usePost = (id: string) => useQuery({ queryKey: postKeys.detail(id), queryFn: () => postApi.get(id) });
/** 프로필 게시물 탭 · 방문 기록 (무한 스크롤). 캐시 모양이 useFeed와 같아 patchPostInCache가 좋아요 · 북마크를 그대로 반영함 */
export const useUserPosts = (username: string) =>
  useInfiniteQuery({
    queryKey: postKeys.byUser(username),
    queryFn: ({ pageParam }) => postApi.byUser(username, pageParam),
    initialPageParam: undefined as string | undefined,
    getNextPageParam: (lastPage) => lastPage.nextCursor ?? undefined,
  });
/** 내 북마크 목록 (#420). 다른 화면에서 저장하거나 해제한 것이 보이게 탭을 열 때마다 다시 불러옴 */
export const useBookmarkedPosts = () =>
  useInfiniteQuery({
    queryKey: postKeys.bookmarked(),
    queryFn: ({ pageParam }) => postApi.bookmarked(pageParam),
    initialPageParam: undefined as string | undefined,
    getNextPageParam: (lastPage) => lastPage.nextCursor ?? undefined,
    refetchOnMount: "always",
  });
/** 방문 지도: 이 사용자의 게시물에 연결된 장소 (게시물을 올리면 postKeys.all 무효화로 함께 갱신) */
export const useUserPlaces = (username: string) =>
  useQuery({ queryKey: postKeys.placesByUser(username), queryFn: () => postApi.placesByUser(username) });
/** 최상위 댓글 (정렬별, 20개씩 무한 스크롤, #233). 답글은 useReplies로 따로 */
export const useComments = (id: string, enabled = true, sort: CommentSort = "oldest") =>
  useInfiniteQuery({
    queryKey: postKeys.comments(id, sort),
    queryFn: ({ pageParam }) => postApi.commentPage(id, sort, pageParam),
    initialPageParam: undefined as string | undefined,
    getNextPageParam: (lastPage) => lastPage.nextCursor ?? undefined,
    enabled,
  });

/** 한 댓글의 답글 ("답글 N개 보기"를 눌렀을 때만 불러옴, 20개씩 "답글 더 보기") */
export const useReplies = (id: string, commentId: string, enabled = true) =>
  useInfiniteQuery({
    queryKey: postKeys.replies(id, commentId),
    queryFn: ({ pageParam }) => postApi.replyPage(id, commentId, pageParam),
    initialPageParam: undefined as string | undefined,
    getNextPageParam: (lastPage) => lastPage.nextCursor ?? undefined,
    enabled,
  });

/** 알림에서 바로 간 댓글 하나 (#319). 없거나 볼 수 없으면(404) 다시 시도하지 않음 */
export const useCommentThread = (id: string, commentId: string | null, enabled = true) =>
  useQuery({
    queryKey: postKeys.commentThread(id, commentId ?? ""),
    queryFn: () => postApi.commentThread(id, commentId!),
    enabled: enabled && !!commentId,
    retry: false,
  });

/**
 * 방금 쓴 답글 (#304 리뷰). 답글을 쓸 때 useAddComment가 넣고, 수정 · 삭제는 다른 댓글 캐시와 같이 고쳐짐
 * 서버에서 불러오지 않아서(enabled: false) 다시 불러오기에도 지워지지 않음
 */
export const useRecentReplies = (id: string, commentId: string) =>
  useQuery({
    queryKey: postKeys.recentReplies(id, commentId),
    queryFn: async (): Promise<InfiniteData<CommentPage>> => ({ pages: [], pageParams: [] }),
    enabled: false,
    staleTime: Infinity,
  });

/**
 * 이 게시물의 댓글 캐시(정렬별 최상위 댓글 · 답글)를 모두 고침
 * update는 페이지 목록과 "답글 목록이면 부모 id, 최상위 목록이면 null"을 받음
 */
function updateCommentCaches(
  qc: QueryClient,
  postId: string,
  update: (pages: CommentPage[], replyParent: string | null) => CommentPage[],
) {
  for (const [key, data] of qc.getQueriesData<InfiniteData<CommentPage>>({ queryKey: postKeys.comments(postId) })) {
    if (!data) continue;
    qc.setQueryData<InfiniteData<CommentPage>>(key, { ...data, pages: update(data.pages, replyParentOf(key)) });
  }
}

/**
 * 캐시에 있는 같은 게시물을 모두 갱신합니다.
 * 목록을 다시 불러오지 않으므로 피드 스크롤 위치와 보고 있던 사진 번호가 그대로 유지됩니다.
 *
 * useFeed는 useInfiniteQuery라 캐시가 { pages: [{items:[...]}, ...] } 구조임.
 * 단건 조회(usePost)는 Post 단일 객체 구조.
 * 두 형태 모두 처리함.
 */
export function patchPostInCache(qc: QueryClient, id: string, patch: (post: Post) => Post) {
  // 1. 무한 스크롤 피드 캐시: { pages: [{ items: Post[], nextCursor }, ...], pageParams: [...] }
  qc.setQueriesData<InfiniteData<{ items: Post[]; nextCursor: number | null }>>(
    { queryKey: postKeys.all },
    (data) => {
      if (!data || !("pages" in data)) return data;
      return {
        ...data,
        pages: data.pages.map((page) => ({
          ...page,
          items: page.items.map((p) => (p.id === id ? patch(p) : p)),
        })),
      };
    },
  );

  // 2. Post[] 목록 캐시 (useUserPosts 등) — 프로필 탭에서도 좋아요·북마크 반영
  qc.setQueriesData<Post[]>({ queryKey: postKeys.all }, (data) => {
    if (!Array.isArray(data)) return data;
    return data.map((p) => (p.id === id ? patch(p) : p));
  });

  // 3. 단건 조회 캐시 (usePost)
  qc.setQueriesData<Post>({ queryKey: postKeys.detail(id) }, (data) => {
    if (!data) return data;
    return patch(data);
  });
}

/**
 * 지운 게시물을 캐시에서 빼기 (#327): 피드 · 프로필 목록에서 빼고 단건 캐시는 지움(다시 불러오면 404라서)
 * 장소 묶음(지도) 캐시는 게시물 id만 들고 있어 모양이 달라서 다시 불러오게 함
 */
export function removePostFromCache(qc: QueryClient, id: string) {
  qc.setQueriesData({ queryKey: postKeys.all }, (data: unknown) => withoutPost(data, id));
  qc.removeQueries({ queryKey: postKeys.detail(id) });
  qc.removeQueries({ queryKey: postKeys.comments(id) });
  qc.invalidateQueries({ queryKey: [...postKeys.all, "feed-places"] });
  qc.invalidateQueries({ queryKey: [...postKeys.all, "user-places"] });
}

/** 게시물 수정 (#327): 성공하면 단건 캐시를 새 내용으로 바꾸고 목록은 다시 불러옴(순서 · 장소 · 미리보기 글이 바뀔 수 있어서) */
export function useUpdatePost(id: string) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (input: Parameters<typeof postApi.update>[1]) => postApi.update(id, input),
    onSuccess: (post) => {
      qc.setQueryData(postKeys.detail(id), post);
      qc.invalidateQueries({ queryKey: postKeys.all, predicate: (q) => q.queryKey[1] !== "detail" });
    },
  });
}

export function useCreatePost() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: postApi.create,
    onSuccess: () => qc.invalidateQueries({ queryKey: postKeys.all }),
  });
}

export function useAddComment(postId: string) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (input: { content: string; parentId: string | null }) => postApi.addComment(postId, input),
    onSuccess: (comment) => {
      // 최상위 댓글: 정렬과 상관없이 최상위 목록 맨 위 (#233, 아직 안 불러온 페이지가 있어도 바로 보이게)
      // 답글: 최상위 목록의 부모 답글 수 +1, 답글 자체는 서버 답글 목록에 끼우지 않고 "방금 쓴 답글"에 (#304 리뷰)
      //       서버 목록 끝에 끼우면 아직 안 불러온 더 오래된 답글보다 앞에 보여 순서가 섞이고,
      //       답글을 펼치기 전이면 첫 페이지에 들어 있지 않아 안 보일 수 있었음
      updateCommentCaches(qc, postId, (pages, replyParent) => {
        if (replyParent) return pages;
        return comment.parentId ? changeReplyCount(pages, comment.parentId, 1) : prependComment(pages, comment);
      });
      if (comment.parentId) {
        qc.setQueryData<InfiniteData<CommentPage>>(postKeys.recentReplies(postId, comment.parentId), (old) => ({
          pages: appendComment(old?.pages ?? [], comment),
          pageParams: old?.pageParams ?? [undefined],
        }));
      }
      patchPostInCache(qc, postId, (p) => ({ ...p, commentCount: p.commentCount + 1 }));
      qc.invalidateQueries({ queryKey: postKeys.commentThread(postId) });
    },
  });
}

export function useUpdateComment(postId: string) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: ({ commentId, content }: { commentId: string; content: string }) =>
      postApi.updateComment(postId, commentId, content),
    onSuccess: (updated) => {
      // 답글 수는 수정 응답에 없을 수 있어서 원래 값을 지킴
      updateCommentCaches(qc, postId, (pages) =>
        mapComments(pages, (c) => (c.id === updated.id ? { ...updated, replyCount: c.replyCount } : c)),
      );
      qc.invalidateQueries({ queryKey: postKeys.commentThread(postId) });
    },
  });
}

export function useDeleteComment(postId: string) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (comment: Pick<PostComment, "id" | "parentId">) => postApi.deleteComment(postId, comment.id),
    onSuccess: (_, comment) => {
      // 화면에서 바로 지운 뒤(정렬별 최상위 · 답글 캐시 모두) 서버 기준으로 다시 불러옴
      // 다시 불러와야 '삭제된 원댓글'의 마지막 답글을 지웠을 때 원댓글도 사라짐 (PR #224 리뷰)
      updateCommentCaches(qc, postId, (pages, replyParent) => {
        const next = deleteFromPages(pages, comment.id);
        return comment.parentId && !replyParent ? changeReplyCount(next, comment.parentId, -1) : next;
      });
      // 백엔드는 대상 댓글 하나만 삭제해서 게시물 댓글 수는 항상 1 줄어듦
      patchPostInCache(qc, postId, (p) => ({ ...p, commentCount: Math.max(0, p.commentCount - 1) }));
      qc.invalidateQueries({ queryKey: postKeys.comments(postId) });
      qc.invalidateQueries({ queryKey: postKeys.commentThread(postId) });
    },
  });
}
