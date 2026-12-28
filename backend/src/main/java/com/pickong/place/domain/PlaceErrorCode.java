package com.pickong.place.domain;

import com.pickong.common.error.ErrorCode;
import lombok.Getter;

/** 장소(place) 모듈 오류 코드. 화면은 message를 그대로 표시합니다. */
@Getter
public enum PlaceErrorCode implements ErrorCode {

    PLACE_NOT_FOUND(404, "장소를 찾을 수 없습니다."),
    PLACE_NOT_MANAGEABLE(409, "이 장소는 관리자 지도에서 수정하거나 삭제할 수 없습니다."),
    PLACE_IMAGE_ALREADY_LINKED(409, "이미 다른 장소에 연결된 사진입니다."),
    PLACE_SUBMISSION_NOT_FOUND(404, "제보를 찾을 수 없습니다."),
    PLACE_SUBMISSION_ALREADY_EXISTS(409, "이미 제보한 장소입니다."),
    /** 대기 상태가 아닌 제보를 다시 승인하거나 반려함 */
    ALREADY_REVIEWED(409, "이미 처리한 제보입니다."),
    SUBMISSION_NAME_REQUIRED(400, "장소 이름을 입력해 주세요."),
    CATEGORY_REQUIRED(400, "카테고리를 선택해 주세요."),
    DESCRIPTION_TOO_LONG(400, "설명은 200자까지 쓸 수 있습니다."),
    SUBMISSION_NO_LOCATION(400, "좌표가 없어 승인할 수 없습니다."),
    /** 위도 · 경도 범위 밖. GeoPoint가 거부한 값을 화면 오류로 바꿉니다. */
    INVALID_COORDINATES(400, "위치를 지정해 주세요."),
    /** 지도 장소 조회 범위가 너무 넓음 (MapBoundsPolicy) */
    BOUNDS_TOO_LARGE(400, "지도를 조금 더 확대해 주세요."),
    REJECT_REASON_REQUIRED(400, "반려 사유를 입력해 주세요."),
    REJECT_REASON_TOO_LONG(400, "반려 사유는 200자까지 쓸 수 있습니다."),
    /** 내 장소 만들기(#312): 장소 이름이 너무 김 (CustomPlaceService.NAME_MAX) */
    NAME_TOO_LONG(400, "장소 이름은 40자까지 쓸 수 있습니다."),
    /** 내 장소 만들기(#312): place_categories에 없는 카테고리 */
    INVALID_CATEGORY(400, "카테고리를 다시 선택해 주세요."),
    /** 핀 색 설정의 키가 빠졌거나, 모르는 방문 상태 · 카테고리 · 색이 있음 */
    INVALID_PIN_COLORS(400, "핀 색 설정을 확인해 주세요."),
    /** 지도 카테고리 칩 설정(#296): 목록이 없거나, 문자열이 아니거나, 모르는 카테고리 · 중복이 있음 */
    INVALID_MAP_CATEGORIES(400, "카테고리 설정을 확인해 주세요."),
    /** 주소 검색(#629): 시도 이름만 넣었거나 결과가 너무 많아 행정안전부 API가 거절함 */
    ADDRESS_QUERY_TOO_BROAD(400, "주소를 조금 더 자세히 입력해 주세요."),
    /** 주소 검색(#629): 고른 주소의 좌표가 없거나 하나로 정해지지 않음, 형식이 틀린 주소 id */
    ADDRESS_LOCATION_NOT_FOUND(404, "이 주소의 위치를 찾지 못했습니다. 지도를 움직여 위치를 맞춰 주세요."),
    /** 주소 검색(#629): 승인키가 없거나 행정안전부 API 호출 · 좌표 변환에 실패함 */
    ADDRESS_SEARCH_UNAVAILABLE(503, "지금은 주소 검색을 쓸 수 없습니다. 지도를 움직여 위치를 맞춰 주세요.");

    private final int status;
    private final String message;

    PlaceErrorCode(int status, String message) {
        this.status = status;
        this.message = message;
    }
}
