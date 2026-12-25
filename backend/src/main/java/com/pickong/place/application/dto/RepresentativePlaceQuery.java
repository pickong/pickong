package com.pickong.place.application.dto;

import com.pickong.common.domain.BoundingBox;

/**
 * 지도 대표 장소 조회 조건.
 *
 * @param area     화면 범위
 * @param zoom     화면의 지도 줌(512px 타일 기준 정수). 칸 크기를 정합니다
 * @param category 장소 카테고리. null이면 전체
 * @param viewerId 보는 회원(내부 id). 이 회원이 저장한 장소는 저장 핀으로 그리므로 후보에서 뺍니다
 */
public record RepresentativePlaceQuery(BoundingBox area, int zoom, String category, long viewerId) {

    public RepresentativePlaceQuery {
        category = category == null || category.isBlank() ? null : category.trim();
    }
}
