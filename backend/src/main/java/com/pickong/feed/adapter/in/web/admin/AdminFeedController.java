package com.pickong.feed.adapter.in.web.admin;

import com.pickong.common.security.AdminPrincipal;
import com.pickong.common.security.CurrentAdmin;
import com.pickong.feed.application.port.in.FeedAdminQueryUseCase;
import com.pickong.feed.application.port.in.FeedModerationUseCase;
import com.pickong.common.error.BusinessException;
import com.pickong.common.error.CommonErrorCode;
import java.util.UUID;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 관리자 게시물 목록 · 상세 · 숨김. 기존 ROLE_ADMIN 인가와 AdminPrincipal 검증을 그대로 사용합니다. */
@RestController
@RequestMapping("/admin/feeds")
public class AdminFeedController {
    private final FeedAdminQueryUseCase feeds;
    private final FeedModerationUseCase moderation;

    public AdminFeedController(FeedAdminQueryUseCase feeds, FeedModerationUseCase moderation) {
        this.feeds = feeds;
        this.moderation = moderation;
    }

    @GetMapping
    public List<AdminFeedResponse> list(@CurrentAdmin AdminPrincipal admin, @RequestParam(required = false) String q) {
        return feeds.list(q).stream().map(AdminFeedResponse::from).toList();
    }

    /**
     * GET /api/v1/admin/feeds/{feedId} — 관리자 게시물 상세(#578). 공개 범위 · 숨김과 관계없이 내용을 봅니다.
     * 잘못된 id 400 INVALID_INPUT, 없거나 삭제된 게시물 404 FEED_NOT_FOUND.
     */
    @GetMapping("/{feedId}")
    public AdminFeedDetailResponse detail(@CurrentAdmin AdminPrincipal admin, @PathVariable String feedId) {
        return AdminFeedDetailResponse.from(feeds.detail(parseId(feedId)));
    }

    @PatchMapping("/{feedId}")
    public AdminFeedResponse setHidden(@CurrentAdmin AdminPrincipal admin, @PathVariable String feedId,
            @RequestBody(required = false) SetFeedHiddenRequest body) {
        if (body == null) throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        return AdminFeedResponse.from(moderation.setHidden(parseId(feedId), body.hiddenValue(), body.reasonValue(), admin.adminId()));
    }

    /** 게시물 공개 id(UUID). 표준 모양이 아니면 400 INVALID_INPUT */
    private static UUID parseId(String feedId) {
        try {
            UUID id = UUID.fromString(feedId);
            if (!id.toString().equalsIgnoreCase(feedId)) throw new IllegalArgumentException();
            return id;
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
    }
}
