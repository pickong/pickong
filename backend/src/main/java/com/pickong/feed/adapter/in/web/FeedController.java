package com.pickong.feed.adapter.in.web;

import com.pickong.feed.application.dto.FeedPlaceGroup;
import com.pickong.feed.domain.model.RegionFilter;
import com.pickong.feed.application.port.in.FeedAccessQueryUseCase;
import com.pickong.feed.application.port.in.FeedCoverUseCase;
import com.pickong.feed.application.port.in.FeedUseCase;
import com.pickong.feed.application.port.in.FeedViewUseCase;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.PathVariable;

import com.pickong.common.domain.BoundingBox;
import com.pickong.common.error.BusinessException;
import com.pickong.common.error.CommonErrorCode;
import com.pickong.common.security.CurrentUser;
import com.pickong.common.security.LoginUser;
import com.pickong.common.security.AdminPrincipal;
import org.springframework.security.core.Authentication;
import com.pickong.feed.adapter.in.web.request.CreateFeedRequest;
import com.pickong.feed.adapter.in.web.request.UpdateFeedRequest;
import com.pickong.feed.adapter.in.web.response.FeedPageResponse;
import com.pickong.feed.adapter.in.web.response.FeedPlaceResponse;
import com.pickong.feed.adapter.in.web.response.FeedResponse;
import com.pickong.feed.application.dto.FeedCursor;
import com.pickong.feed.application.dto.RecommendedCursor;
import com.pickong.feed.application.dto.FeedPage;
import com.pickong.feed.domain.FeedErrorCode;

@Validated
@RestController
@RequestMapping("/feeds")
public class FeedController {

    private final FeedUseCase feedUseCase;
    // 응답 직전에 작성자, 사진 주소, 장소, 좋아요 · 북마크 여부를 붙임 (공개 범위 검사는 feedUseCase가 먼저 끝냄)
    private final FeedViewUseCase feedViewUseCase;

    // 경로의 게시물 공개 id(UUID) → 내부 id. 형식이 틀리거나 없으면 404 (#200)
    private final FeedAccessQueryUseCase feedAccessQueryUseCase;

    // 대표 사진(첫 사진)의 서명 주소 (GET /feeds/{id}/cover)
    private final FeedCoverUseCase feedCoverUseCase;

    public FeedController(FeedUseCase feedUseCase, FeedViewUseCase feedViewUseCase, FeedAccessQueryUseCase feedAccessQueryUseCase,
            FeedCoverUseCase feedCoverUseCase) {
        this.feedAccessQueryUseCase = feedAccessQueryUseCase;
        this.feedUseCase = feedUseCase;
        this.feedViewUseCase = feedViewUseCase;
        this.feedCoverUseCase = feedCoverUseCase;
    }

    // ----목록 조회는 임의로 최대 50까지 허용(필요 시 @Max()에서 수정 해주세요----

    // 단건 상세조회
    @GetMapping("/{feedId}")
    public FeedResponse getFeed(@PathVariable String feedId,
            @CurrentUser(required = false) LoginUser viewer, Authentication authentication) {
        boolean admin = authentication != null && authentication.isAuthenticated()
                && authentication.getPrincipal() instanceof AdminPrincipal principal && principal.adminId() != null && principal.adminId() > 0
                && authentication.getAuthorities().stream().anyMatch(role -> role.getAuthority().equals("ROLE_ADMIN"));
        Long viewerId = viewer == null ? null : viewer.userId();
        return FeedResponse.from(feedViewUseCase.viewOf(feedUseCase.getFeed(feedAccessQueryUseCase.idOf(feedId), viewerId, admin), viewerId));
    }

    /**
     * 대표 사진 주소가 302로 보내는 서명 주소를 브라우저가 다시 묻지 않고 쓰는 시간.
     * 서명 주소는 30분 단위로 맞춘 시각부터 1시간 유효라 받는 순간 최소 30분 남음 → 그보다 짧게
     */
    private static final Duration COVER_CACHE = Duration.ofMinutes(25);

    /**
     * GET /api/v1/feeds/{feedId}/cover — 게시물 대표 사진(첫 사진) 열기.
     * 상세 조회와 같은 공개 범위 검사(비로그인은 전체 공개만) → 볼 수 있으면 302로 1시간 서명 주소.
     * 바뀌지 않는 주소라 채팅의 게시물 카드 · 링크 미리보기처럼 오래 남는 곳에 씀 (게시물 응답의 photos[].url은 1시간 뒤 만료)
     * 볼 수 없으면 404 FEED_NOT_FOUND, 사진이 없으면 404 FEED_PHOTO_NOT_FOUND
     */
    @GetMapping("/{feedId}/cover")
    public ResponseEntity<Void> getCover(@PathVariable String feedId, @CurrentUser(required = false) LoginUser viewer) {
        Long viewerId = viewer == null ? null : viewer.userId();
        var feed = feedUseCase.getFeed(feedAccessQueryUseCase.idOf(feedId), viewerId, false);
        String url = feedCoverUseCase.coverPhotoUrl(feed)
                .orElseThrow(() -> new BusinessException(FeedErrorCode.FEED_PHOTO_NOT_FOUND));
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(URI.create(url))
                .cacheControl(CacheControl.maxAge(COVER_CACHE).cachePrivate())
                .build();
    }

    // 피드 목록 조회. tab=recommended(추천) | tab=following(팔로잉). limit은 1~50 사이만 허용
    // cursor: 이전 응답의 nextCursor 값 그대로 (첫 요청 시 생략). 형식이 틀리면 400 INVALID_CURSOR (#200)
    // 로그인 필수 — 비로그인 요청 시 401 반환
    @GetMapping
    public FeedPageResponse getFeeds(
            @RequestParam @NotNull(message = "탭은 필수입니다.") String tab,
            @CurrentUser LoginUser user,
            @RequestParam(required = false) String cursor,
            @RequestParam @Min(value = 1, message = "limit은 1 이상이어야 합니다") @Max(value = 50, message = "limit은 50 이하이어야 합니다") int limit,
            @RequestParam(required = false) String region) {
        // recommended, following 외 tab 값은 400 반환
        if (!tab.equals("recommended") && !tab.equals("following")) {
            throw new BusinessException(FeedErrorCode.INVALID_TAB);
        }
        Long userId = user.userId();
        FeedPage page = tab.equals("following")
                ? feedUseCase.getFollowingFeeds(userId, FeedCursor.decode(cursor), limit)
                : feedUseCase.getRecommendedFeedsInRegions(userId, RegionFilter.parse(region), RecommendedCursor.decode(cursor), limit);
        return FeedPageResponse.of(
                feedViewUseCase.viewsOf(page.getFeeds(), userId).stream().map(FeedResponse::from).toList(),
                page.getNextCursor(),
                page.isHasNext());
    }

    // 피드 지도 장소 목록 조회 — 로그인 필수 (피드 목록과 같음, 비로그인 401)
    // tab=recommended(추천: 다른 사람의 PUBLIC) | tab=following(팔로잉: 내 글 + 팔로우한 사람의 PUBLIC, FOLLOWERS)
    @GetMapping("/places")
    public List<FeedPlaceResponse> getFeedPlaces(
            @RequestParam @NotNull(message = "탭은 필수입니다.") String tab,
            @CurrentUser LoginUser user,
            @RequestParam(required = false) String region) {
        // 지역 필터는 추천 탭만 (#122). 팔로잉 탭에 온 region은 읽지 않음
        List<FeedPlaceGroup> groups = tab.equals("recommended")
                ? feedUseCase.getRecommendedFeedPlacesInRegions(user.userId(), RegionFilter.parse(region))
                : feedUseCase.getFeedPlaces(tab, user.userId());
        return groups.stream()
                .map(FeedPlaceResponse::from)
                .toList();
    }

    /**
     * GET /api/v1/feeds/places/in-bounds?bbox=서,남,동,북&category= — 지도 범위 게시물 장소 (#300, 지도탭 표시 범위의 '게시물 장소').
     * 내가 볼 수 있는 모든 게시물(내 글 + 차단 사이가 아닌 회원의 PUBLIC + 팔로우한 사람의 FOLLOWERS)에 올라간 장소 중 화면 범위 안의 것.
     * 응답 모양은 피드 지도(GET /feeds/places)와 같음. 로그인 필수.
     * bbox가 없거나 형식이 틀리면 400 INVALID_INPUT, 한 변이 16km를 넘으면 400 BOUNDS_TOO_LARGE
     */
    @GetMapping("/places/in-bounds")
    public List<FeedPlaceResponse> getFeedPlacesInBounds(
            @RequestParam String bbox,
            @RequestParam(required = false) String category,
            @CurrentUser LoginUser user) {
        BoundingBox box;
        try {
            box = BoundingBox.parse(bbox);
        } catch (IllegalArgumentException invalid) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        return feedUseCase.getFeedPlacesInBounds(user.userId(), box, category).stream()
                .map(FeedPlaceResponse::from)
                .toList();
    }

    // 피드 생성 — 로그인 필수
    @PostMapping
    public FeedResponse createFeed(
            @CurrentUser LoginUser user,
            @Valid @RequestBody CreateFeedRequest request) {
        return FeedResponse.from(feedViewUseCase.viewOf(feedUseCase.createFeed(request.toCommand(user.userId())), user.userId()));
    }

    // 피드 수정 — 로그인 필수, 본인 피드만 가능
    @PutMapping("/{feedId}")
    public FeedResponse updateFeed(
            @PathVariable String feedId,
            @CurrentUser LoginUser user,
            @Valid @RequestBody UpdateFeedRequest request) {
        return FeedResponse.from(feedViewUseCase.viewOf(feedUseCase.updateFeed(feedAccessQueryUseCase.idOf(feedId), user.userId(), request.toCommand()), user.userId()));
    }

    // 피드 삭제 — 로그인 필수, 본인 피드만 가능, 204 No Content (댓글 삭제와 같게). 하드 삭제라 댓글, 반응도 같이 지워짐
    @DeleteMapping("/{feedId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteFeed(
            @PathVariable String feedId,
            @CurrentUser LoginUser user) {
        feedUseCase.deleteFeed(feedAccessQueryUseCase.idOf(feedId), user.userId());
    }


}
