package com.pickong.collection.domain;

import com.pickong.common.error.ErrorCode;
import lombok.Getter;

/** 컬렉션(collection) 모듈 오류 코드. 화면은 message를 그대로 표시합니다. */
@Getter
public enum CollectionErrorCode implements ErrorCode {

    /** 제목이 없거나 공백뿐 (mock과 같은 코드) */
    NO_TITLE(400, "컬렉션 이름을 입력해 주세요."),
    /** 제목이 Collection.MAX_TITLE_LENGTH(30자)를 넘음 */
    TITLE_TOO_LONG(400, "컬렉션 이름은 30자까지 쓸 수 있습니다."),
    /** 설명이 Collection.MAX_DESCRIPTION_LENGTH(200자)를 넘음 */
    DESCRIPTION_TOO_LONG(400, "설명은 200자까지 쓸 수 있습니다."),
    /** PUBLIC · FOLLOWERS · PRIVATE가 아님 */
    INVALID_VISIBILITY(400, "공개 범위를 확인해 주세요."),
    /** LIME · GREEN · BROWN이 아님 */
    INVALID_PIN_COLOR(400, "핀 색을 확인해 주세요."),
    INVALID_COLLECTION_PRICE(400, "가격은 500원부터 50,000원까지 100원 단위로 입력해 주세요."),
    PAID_COLLECTION_REQUIRES_PUBLIC(400, "유료 컬렉션은 전체 공개만 가능합니다."),
    INVALID_COLLECTION_SALE_STATUS(400, "판매 상태를 확인해 주세요."),
    CREATOR_SELLING_NOT_ALLOWED(403, "활동 중인 승인 크리에이터만 판매할 수 있습니다."),
    COLLECTION_NOT_ON_SALE(409, "판매 중인 컬렉션만 구매 버전을 만들 수 있습니다."),
    COLLECTION_SNAPSHOT_LOCATION_INVALID(409, "장소 좌표가 없어 구매 버전을 만들 수 없습니다."),
    COLLECTION_NOT_READY_FOR_SALE(409, "판매할 수 있는 공개 장소가 3곳 이상 필요합니다."),
    COLLECTION_SALE_CONFLICT(409, "장소 정보가 변경 중입니다. 다시 시도해 주세요."),
    COLLECTION_SALE_BLOCKED(409, "관리자가 판매를 중지한 컬렉션입니다."),
    COLLECTION_MODERATION_CONFLICT(409, "현재 상태에서는 이 작업을 할 수 없습니다."),
    /** 핀 아이콘이 Collection.MAX_PIN_ICON_LENGTH(30자, ERD pin_icon 길이)를 넘음 */
    PIN_ICON_TOO_LONG(400, "핀 아이콘을 확인해 주세요."),
    /** 담을 · 순서를 바꿀 장소를 하나도 보내지 않음 */
    NO_PLACE_SELECTED(400, "장소를 골라 주세요."),
    /** 순서를 바꿀 컬렉션을 하나도 보내지 않음 (PUT /collections/reorder, #584) */
    NO_COLLECTION_SELECTED(400, "컬렉션을 골라 주세요."),
    /** 한 번에 담는 장소가 CollectionCommandService.MAX_PLACES_PER_ADD(100곳)를 넘음 (저장 장소 API와 같은 상한) */
    TOO_MANY_PLACES(400, "한 번에 100곳까지 담을 수 있습니다."),
    /** 내 지도에 저장하지 않은 장소(형식이 틀린 id · 삭제된 장소 포함)가 섞임. 하나라도 있으면 아무것도 담지 않음 */
    PLACE_NOT_SAVED(400, "내 지도에 저장한 장소만 담을 수 있습니다."),
    /** 없거나, 삭제됐거나, 볼 수 없는 컬렉션 (공개 범위 밖 · 차단 · 관리자 숨김). 있다는 사실도 드러내지 않음 */
    COLLECTION_NOT_FOUND(404, "컬렉션을 찾을 수 없습니다."),
    /** 볼 수는 있지만 내 컬렉션이 아님 (수정 · 삭제) */
    COLLECTION_NOT_OWNER(403, "내 컬렉션만 수정 · 삭제할 수 있습니다."),
    /** 판매 버전 목록 · 상세는 소유자만 (볼 수 있는 남의 컬렉션. 볼 수 없으면 COLLECTION_NOT_FOUND) */
    COLLECTION_VERSIONS_OWNER_ONLY(403, "판매 버전은 내 컬렉션에서만 볼 수 있습니다."),
    /** 그 번호의 판매 버전이 없음 (형식이 틀린 번호 포함) */
    COLLECTION_VERSION_NOT_FOUND(404, "판매 버전을 찾을 수 없습니다."),
    /** 관리자가 숨긴 컬렉션은 소유자도 수정 · 장소 추가를 할 수 없음 (삭제는 가능) */
    COLLECTION_HIDDEN(400, "숨김 처리된 컬렉션은 수정할 수 없습니다."),
    COLLECTION_PURCHASE_PREPARE_UNAVAILABLE(409, "결제 준비를 아직 사용할 수 없습니다."),
    COLLECTION_PRICE_MISMATCH(409, "결제 금액이 현재 판매 가격과 다릅니다."),
    SELF_COLLECTION_PURCHASE(403, "내 컬렉션은 구매할 수 없습니다."),
    BUYER_NOT_ACTIVE(403, "구매할 수 없는 계정 상태입니다."),
    CREATOR_FEE_RATE_UNAVAILABLE(409, "판매자의 수수료율을 확인할 수 없습니다."),
    ALREADY_PURCHASED(409, "이미 구매한 컬렉션입니다."),
    PURCHASE_NOT_FOUND(404, "구매 내역을 찾을 수 없습니다."),
    PURCHASE_SNAPSHOT_CLOSED(403, "환불된 구매의 내용은 볼 수 없습니다."),
    /** 관리자가 숨긴 컬렉션은 구매자도 산 버전을 볼 수 없음 (판매자 정지 · 탈퇴, 삭제, 무료 전환은 계속 열람) */
    PURCHASE_SNAPSHOT_HIDDEN(403, "운영 정책에 따라 지금은 볼 수 없는 컬렉션입니다."),
    REFUND_BLOCKED(409, "현재 구매 상태에서는 이 요청을 처리할 수 없습니다."),
    /** 1~5 정수가 아님 */
    INVALID_RATING(400, "별점은 1점부터 5점까지 정수로 입력해 주세요."),
    /** 유료가 아님 */
    RATING_PAID_ONLY(400, "유료 컬렉션에만 별점을 남길 수 있습니다."),
    /** 볼 수 있지만 환불되지 않은 구매가 없음 */
    RATING_REQUIRES_PURCHASE(403, "구매를 유지한 사람만 별점을 남길 수 있습니다.");

    private final int status;
    private final String message;

    CollectionErrorCode(int status, String message) {
        this.status = status;
        this.message = message;
    }
}
