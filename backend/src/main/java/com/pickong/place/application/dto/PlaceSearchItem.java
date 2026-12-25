package com.pickong.place.application.dto;

import java.util.UUID;

/**
 * 이름 · 주소로 찾은 공개 장소 한 곳 (PlaceSearchUseCase). 화면에 그대로 보여 줄 수 있는 값만 담습니다.
 *
 * @param sourceType 장소 출처 (SYSTEM 등)
 * @param imageUrl   장소 기본 사진 주소. 없으면 null
 */
public record PlaceSearchItem(
        UUID publicId,
        String name,
        String address,
        String region,
        double latitude,
        double longitude,
        String category,
        String sourceType,
        String visibility,
        String description,
        String imageUrl) {
}
