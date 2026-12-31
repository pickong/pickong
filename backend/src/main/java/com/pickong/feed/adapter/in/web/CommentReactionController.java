package com.pickong.feed.adapter.in.web;

import com.pickong.feed.application.port.in.FeedAccessQueryUseCase;
import com.pickong.common.security.CurrentUser;
import com.pickong.common.security.LoginUser;
import com.pickong.feed.application.port.in.CommentReactionUseCase;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@Validated
@RestController
@RequestMapping("/feeds/{feedId}/comments/{commentId}/likes")
public class CommentReactionController {

    private final CommentReactionUseCase commentReactionUseCase;

    // 경로의 게시물 공개 id(UUID) → 내부 id. 형식이 틀리거나 없으면 404 (#200)
    private final FeedAccessQueryUseCase feedAccessQueryUseCase;

    public CommentReactionController(CommentReactionUseCase commentReactionUseCase, FeedAccessQueryUseCase feedAccessQueryUseCase) {
        this.feedAccessQueryUseCase = feedAccessQueryUseCase;
        this.commentReactionUseCase = commentReactionUseCase;
    }

    // 댓글 좋아요 추가 — 성공 시 201 Created
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public void likeComment(
            @PathVariable String feedId,
            @PathVariable @Positive(message = "댓글 id를 확인해 주세요.") Long commentId,
            @CurrentUser LoginUser user) {
        commentReactionUseCase.likeComment(feedAccessQueryUseCase.idOf(feedId), commentId, user.userId());
    }

    // 댓글 좋아요 취소 — 성공 시 204 No Content
    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unlikeComment(
            @PathVariable String feedId,
            @PathVariable @Positive(message = "댓글 id를 확인해 주세요.") Long commentId,
            @CurrentUser LoginUser user) {
        commentReactionUseCase.unlikeComment(feedAccessQueryUseCase.idOf(feedId), commentId, user.userId());
    }
}
