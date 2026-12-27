package com.pickong.place.application.dto;

/**
 * 지도 범위 조회 조건. 경도 west~east, 위도 south~north.
 *
 * @param category 장소 카테고리. null이면 전체
 * @param system   출처가 SYSTEM인 장소만(true) · SYSTEM이 아닌 장소만(false). null이면 전체
 * @param notSavedBy 이 회원(내부 id)이 저장한 장소를 뺍니다. 저장 핀을 따로 그리는 화면에서 두 번 세지 않게 합니다. null이면 빼지 않음
 * @param zoom     화면의 지도 줌(512px 타일 기준 정수). 묶는 격자 한 칸의 크기를 정합니다. null이면 범위 크기로 정함
 */
public record PlaceMapQuery(
        double west, double south, double east, double north, String category, Boolean system, Long notSavedBy,
        Integer zoom) {

    public PlaceMapQuery {
        category = category == null || category.isBlank() ? null : category.trim();
    }

    /** 출처를 거르지 않는 조건 */
    public PlaceMapQuery(double west, double south, double east, double north, String category) {
        this(west, south, east, north, category, null, null, null);
    }

    /** 저장 여부 · 줌을 정하지 않은 조건 */
    public PlaceMapQuery(double west, double south, double east, double north, String category, Boolean system) {
        this(west, south, east, north, category, system, null, null);
    }
}
