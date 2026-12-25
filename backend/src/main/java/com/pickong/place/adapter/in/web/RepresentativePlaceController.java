package com.pickong.place.adapter.in.web;

import com.pickong.common.domain.BoundingBox;
import com.pickong.common.error.BusinessException;
import com.pickong.common.error.CommonErrorCode;
import com.pickong.common.security.CurrentUser;
import com.pickong.common.security.LoginUser;
import com.pickong.place.adapter.in.web.response.RepresentativePlacesResponse;
import com.pickong.place.application.dto.RepresentativePlaceQuery;
import com.pickong.place.application.port.in.RepresentativePlaceUseCase;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 지도 대표 장소 (common 5.32). 지도를 축소했을 때 숫자 묶음 대신 보여 줄 SYSTEM 장소를 격자 칸마다 몇 곳씩 돌려줍니다.
 * <p>고정 경로 {@code /places/representatives}는 장소 상세의 변수 경로 {@code /places/{placeId}}(savedplace)보다 먼저 선택됩니다.
 */
@RestController
public class RepresentativePlaceController {

    private final RepresentativePlaceUseCase representatives;

    public RepresentativePlaceController(RepresentativePlaceUseCase representatives) {
        this.representatives = representatives;
    }

    /**
     * GET /api/v1/places/representatives?bbox=&zoom=&category= — 로그인 필수. 내가 저장한 장소는 빠집니다.
     * bbox(서,남,동,북)나 zoom이 없거나 형식 · 범위가 틀리면 400 {@code INVALID_INPUT}, 한 변이 16km를 넘으면 400 {@code BOUNDS_TOO_LARGE}입니다.
     * 화면에 걸친 칸은 화면 밖 부분까지 보고 고르므로, 범위 바로 바깥의 장소가 들어올 수 있습니다.
     */
    @GetMapping("/places/representatives")
    public RepresentativePlacesResponse representatives(
            @CurrentUser LoginUser viewer,
            @RequestParam(required = false) String bbox,
            @RequestParam(required = false) Integer zoom,
            @RequestParam(required = false) String category) {
        if (zoom == null) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        return RepresentativePlacesResponse.from(representatives.findRepresentatives(
                new RepresentativePlaceQuery(area(bbox), zoom, category, viewer.userId())));
    }

    private static BoundingBox area(String bbox) {
        try {
            return BoundingBox.parse(bbox);
        } catch (IllegalArgumentException exception) {
            // 없음, 네 값이 아님, NumberFormatException(숫자 아님), 좌표 범위 · 순서 오류
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
    }
}
