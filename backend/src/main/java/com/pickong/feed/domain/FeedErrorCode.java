package com.pickong.feed.domain;

import com.pickong.common.error.ErrorCode;
import lombok.Getter;

/** 게시물(feed) 모듈 오류 코드. */
@Getter
public enum FeedErrorCode implements ErrorCode {

    FEED_NOT_FOUND(404, "피드를 찾을 수 없습니다"),
    FEED_HIDE_REASON_REQUIRED(400, "숨김 사유를 입력해 주세요."),
    FEED_MODERATION_REASON_TOO_LONG(400, "사유는 200자까지 쓸 수 있습니다."),
    FEED_STATE_CONFLICT(409, "게시물 상태가 변경되었습니다. 다시 확인해 주세요."),
    FEED_INVALID_REGION(400, "지역을 다시 골라 주세요."),
    INVALID_TAB(400, "tab은 recommended 또는 following만 허용됩니다"),
    /** 지도 범위 게시물 장소(#300): 한 변이 16km를 넘음 (place의 지도 조회와 같은 코드 · 문구) */
    BOUNDS_TOO_LARGE(400, "지도를 조금 더 확대해 주세요."),
    INVALID_CURSOR(400, "cursor 형식이 올바르지 않습니다. 이전 응답의 nextCursor를 그대로 보내 주세요"),
    INVALID_COMMENT_SORT(400, "sort는 oldest 또는 newest만 허용됩니다"),
    // 같은 사진 id를 한 게시물에 두 번 보냄
    FEED_PHOTO_DUPLICATED(400, "같은 사진을 두 번 올릴 수 없습니다."),
    // 사진 한 장은 게시물 하나에만 연결함 (한 게시물을 지우면 다른 게시물의 사진이 깨지지 않게)
    FEED_PHOTO_IN_USE(409, "이미 다른 게시물에 올린 사진입니다. 사진을 새로 올려 주세요."),
    // 게시물 항목 (#308): 사진 10장 · 텍스트 10개까지, 따로 셈
    FEED_PHOTO_LIMIT_EXCEEDED(400, "사진은 10장까지 올릴 수 있습니다."),
    FEED_NOTE_LIMIT_EXCEEDED(400, "텍스트는 10개까지 넣을 수 있습니다."),
    // 텍스트는 글이 곧 내용이라 비울 수 없음
    FEED_NOTE_CONTENT_REQUIRED(400, "텍스트 내용을 써 주세요."),
    // 한마디는 본문 나누기를 켰을 때만 받음. 끈 채 보내면 말없이 버리지 않고 거절함
    FEED_PHOTO_CAPTION_NOT_ALLOWED(400, "사진마다 한마디 쓰기를 켜야 한마디를 쓸 수 있습니다."),
    // 본문 나누기를 켜면 게시물 본문은 선택이지만, 게시물 본문 · 한마디 · 텍스트 중 글이 하나는 있어야 함
    FEED_TEXT_REQUIRED(400, "본문이나 한마디, 텍스트 중 하나는 써 주세요."),
    FEED_ITEM_TEXT_TOO_LONG(400, "한마디와 텍스트는 500자까지 쓸 수 있습니다."),
    // 대표 사진 주소(GET /feeds/{id}/cover)를 열었는데 확인이 끝난 사진이 없음
    FEED_PHOTO_NOT_FOUND(404, "게시물 사진을 찾을 수 없습니다"),
    COMMENT_NOT_FOUND(404, "댓글을 찾을 수 없습니다"),
    COMMENT_REPLY_DEPTH_EXCEEDED(400, "대댓글에는 답글을 달 수 없습니다"),
    COMMENT_FEED_MISMATCH(400, "댓글이 해당 피드에 속하지 않습니다"),
    COMMENT_ALREADY_DELETED(400, "삭제된 댓글에는 답글을 달 수 없습니다"),
    COMMENT_HIDDEN(400, "숨김 처리된 댓글입니다"),
    ALREADY_LIKED(409, "이미 좋아요를 눌렀습니다"),
    LIKE_NOT_FOUND(404, "좋아요를 누르지 않았습니다"),
    ALREADY_BOOKMARKED(409, "이미 북마크했습니다"),
    BOOKMARK_NOT_FOUND(404, "북마크하지 않았습니다"),
    ALREADY_COMMENT_LIKED(409, "이미 좋아요한 댓글입니다"),
    FEED_NOT_OWNER(403, "피드 작성자만 수정·삭제할 수 있습니다"),
    COMMENT_LIKE_NOT_FOUND(404, "댓글 좋아요를 찾을 수 없습니다"),
    COMMENT_NOT_OWNER(403, "댓글 작성자만 수정·삭제할 수 있습니다");

    private final int status;
    private final String message;

    FeedErrorCode(int status, String message) {
        this.status = status;
        this.message = message;
    }
}
