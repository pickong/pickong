package com.pickong.feed.adapter.in.web;

import com.pickong.feed.application.port.in.FeedAccessQueryUseCase;
import com.pickong.common.security.CurrentUser;
import com.pickong.common.security.LoginUser;
import com.pickong.common.security.AdminPrincipal;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import com.pickong.feed.adapter.in.web.request.CreateCommentRequest;
import com.pickong.feed.adapter.in.web.request.UpdateCommentRequest;
import com.pickong.feed.adapter.in.web.response.CommentPageResponse;
import com.pickong.feed.adapter.in.web.response.CommentResponse;
import com.pickong.feed.adapter.in.web.response.CommentThreadResponse;
import com.pickong.feed.application.dto.CommentPage;
import com.pickong.feed.application.dto.CommentSort;
import com.pickong.feed.application.dto.CommentThread;
import com.pickong.feed.domain.model.Comment;
import java.util.List;
import com.pickong.feed.application.port.in.CommentUseCase;
import com.pickong.feed.application.port.in.CommentViewUseCase;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@Validated
@RestController
@RequestMapping("/feeds/{feedId}/comments")
public class CommentController {

    private final CommentUseCase commentUseCase;
    // 응답 직전에 작성자 요약을 붙임 (공개 범위 · 숨김 검사는 commentUseCase가 먼저 끝냄)
    private final CommentViewUseCase commentViewUseCase;

    // 경로의 게시물 공개 id(UUID) → 내부 id. 형식이 틀리거나 없으면 404 (#200)
    private final FeedAccessQueryUseCase feedAccessQueryUseCase;

    public CommentController(CommentUseCase commentUseCase, CommentViewUseCase commentViewUseCase, FeedAccessQueryUseCase feedAccessQueryUseCase) {
        this.feedAccessQueryUseCase = feedAccessQueryUseCase;
        this.commentUseCase = commentUseCase;
        this.commentViewUseCase = commentViewUseCase;
    }

    // 댓글 목록 조회 (최상위 댓글만) — 로그인 필수. 정렬은 sort (기본 오래된순)
    @GetMapping
    public CommentPageResponse getComments(
            @PathVariable String feedId,
            @RequestParam(required = false) Long cursor,
            @RequestParam @Min(value = 1, message = "limit은 1 이상이어야 합니다") @Max(value = 50, message = "limit은 50 이하이어야 합니다") int limit,
            // oldest(기본, 오래된순) | newest(최신순). 그 밖의 값은 400 INVALID_COMMENT_SORT (#225)
            @RequestParam(required = false) String sort,
            @CurrentUser(required = false) LoginUser viewer, Authentication authentication) {
        CommentPage page = commentUseCase.getComments(feedAccessQueryUseCase.idOf(feedId), cursor, limit, viewer == null ? null : viewer.userId(),
                isAdmin(authentication), CommentSort.from(sort));
        return CommentPageResponse.of(
                commentViewUseCase.viewsOf(page.getComments()).stream().map(view -> CommentResponse.from(view, postIdOf(feedId), viewerIdOf(viewer), isAdmin(authentication))).toList(),
                page.getNextCursor(),
                page.isHasNext()
        );
    }

    // 대댓글 목록 조회 — 로그인 필수
    @GetMapping("/{commentId}/replies")
    public CommentPageResponse getReplies(
            @PathVariable String feedId,
            @PathVariable @Positive(message = "댓글 id를 확인해 주세요.") Long commentId,
            @RequestParam(required = false) Long cursor,
            @RequestParam @Min(value = 1, message = "limit은 1 이상이어야 합니다") @Max(value = 50, message = "limit은 50 이하이어야 합니다") int limit,
            @CurrentUser(required = false) LoginUser viewer, Authentication authentication) {
        CommentPage page = commentUseCase.getReplies(feedAccessQueryUseCase.idOf(feedId), commentId, cursor, limit, viewer == null ? null : viewer.userId(), isAdmin(authentication));
        return CommentPageResponse.of(
                commentViewUseCase.viewsOf(page.getComments()).stream().map(view -> CommentResponse.from(view, postIdOf(feedId), viewerIdOf(viewer), isAdmin(authentication))).toList(),
                page.getNextCursor(),
                page.isHasNext()
        );
    }

    // 댓글 하나 조회 — 알림에서 그 댓글로 바로 갈 때 씀 (#319). 답글이면 원래 댓글과 함께
    // 목록과 같은 기준으로 볼 수 없으면 404 COMMENT_NOT_FOUND
    @GetMapping("/{commentId}")
    public CommentThreadResponse getComment(
            @PathVariable String feedId,
            @PathVariable @Positive(message = "댓글 id를 확인해 주세요.") Long commentId,
            @CurrentUser(required = false) LoginUser viewer, Authentication authentication) {
        CommentThread thread = commentUseCase.getThread(feedAccessQueryUseCase.idOf(feedId), commentId,
                viewer == null ? null : viewer.userId(), isAdmin(authentication));
        List<Comment> comments = thread.reply() == null ? List.of(thread.comment()) : List.of(thread.comment(), thread.reply());
        List<CommentResponse> views = commentViewUseCase.viewsOf(comments).stream()
                .map(view -> CommentResponse.from(view, postIdOf(feedId), viewerIdOf(viewer), isAdmin(authentication))).toList();
        return new CommentThreadResponse(views.get(0), views.size() > 1 ? views.get(1) : null);
    }

    // 댓글 작성 (parentId 있으면 대댓글) — 로그인 필수, 생성 성공 시 201 Created
    @PostMapping
    public ResponseEntity<CommentResponse> createComment(
            @PathVariable String feedId,
            @CurrentUser LoginUser user,
            @Valid @RequestBody CreateCommentRequest request) {
        CommentResponse response = CommentResponse.from(
                commentViewUseCase.viewOf(commentUseCase.createComment(feedAccessQueryUseCase.idOf(feedId), request.toCommand(user.userId()))), postIdOf(feedId), user.userId(), false);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    // 댓글 수정 — 로그인 필수, 본인 댓글만 가능
    @PutMapping("/{commentId}")
    public CommentResponse updateComment(
            @PathVariable String feedId,
            @PathVariable @Positive(message = "댓글 id를 확인해 주세요.") Long commentId,
            @CurrentUser LoginUser user,
            @Valid @RequestBody UpdateCommentRequest request) {
        return CommentResponse.from(
                commentViewUseCase.viewOf(commentUseCase.updateComment(feedAccessQueryUseCase.idOf(feedId), commentId, user.userId(), request.toCommand())), postIdOf(feedId), user.userId(), false);
    }

    // 댓글 삭제 — 로그인 필수, 본인 댓글만 가능, 삭제 성공 시 204 No Content
    @DeleteMapping("/{commentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteComment(
            @PathVariable String feedId,
            @PathVariable @Positive(message = "댓글 id를 확인해 주세요.") Long commentId,
            @CurrentUser LoginUser user) {
        commentUseCase.deleteComment(feedAccessQueryUseCase.idOf(feedId), commentId, user.userId());
    }

    // 응답에 넣을 게시물 공개 id. idOf가 형식을 이미 확인해서 여기서는 표준 모양(소문자)으로만 맞춤
    private static String postIdOf(String feedId) {
        return UUID.fromString(feedId).toString();
    }

    private static Long viewerIdOf(LoginUser viewer) {
        return viewer == null ? null : viewer.userId();
    }

    private static boolean isAdmin(Authentication authentication) {
        return authentication != null && authentication.isAuthenticated()
                && authentication.getPrincipal() instanceof AdminPrincipal principal && principal.adminId() != null && principal.adminId() > 0
                && authentication.getAuthorities().stream().anyMatch(role -> role.getAuthority().equals("ROLE_ADMIN"));
    }
}
