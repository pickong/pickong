package com.pickong.savedplace.domain;

import com.pickong.common.error.ErrorCode;
import lombok.Getter;

/** 저장 장소(savedplace) 모듈 오류 코드. 화면은 message를 그대로 표시합니다. */
@Getter
public enum SavedPlaceErrorCode implements ErrorCode {

    /** 저장할 장소가 하나도 없음 */
    NO_PLACE_SELECTED(400, "저장할 장소를 선택해 주세요."),
    /** 한 번에 다루는 개수를 넘음 (SavedPlaceCommandService.MAX_IDS_PER_REQUEST) */
    TOO_MANY_PLACES(400, "한 번에 너무 많은 장소를 고르셨습니다."),
    /** 없거나 볼 수 없는 장소 (삭제됨, 다른 회원의 비공개 장소) */
    PLACE_NOT_FOUND(404, "장소를 찾을 수 없습니다."),
    INVALID_SOURCE(400, "저장 경로를 확인해 주세요."),
    INVALID_VISIT_STATUS(400, "방문 상태를 확인해 주세요."),
    MEMO_TOO_LONG(400, "메모는 500자까지 쓸 수 있습니다."),
    /**
     * 저장하면서 컬렉션에 담기(collectionIds, add · set · removeCollectionIds)는 아직 없습니다 (8.1 #13).
     * 받고 무시하면 성공처럼 보이므로 명시적으로 거절합니다. 빈 목록은 받습니다.
     */
    COLLECTION_LINK_NOT_SUPPORTED(400, "컬렉션에 담기는 아직 지원하지 않습니다."),
    /** 없거나 남의 저장 장소 (남의 것이 있다는 사실도 드러내지 않음) */
    SAVED_PLACE_NOT_FOUND(404, "저장한 장소를 찾을 수 없습니다."),
    /** 저장 장소 하나에 붙일 수 있는 사진 수를 넘음 (SavedPlacePhotoService.MAX_PHOTOS_PER_SAVED_PLACE, 지금은 1장) */
    SAVED_PLACE_PHOTO_LIMIT(409, "사진은 한 장만 올릴 수 있습니다. 기존 사진을 지운 뒤 다시 올려 주세요."),
    /** 이미 어느 저장 장소에 붙은 사진 (사진 한 장은 저장 장소 하나에만) */
    PHOTO_ALREADY_ATTACHED(409, "이미 등록된 사진입니다."),
    /** 없거나 이 저장 장소의 사진이 아님 (#293) */
    SAVED_PLACE_PHOTO_NOT_FOUND(404, "사진을 찾을 수 없습니다.");

    private final int status;
    private final String message;

    SavedPlaceErrorCode(int status, String message) {
        this.status = status;
        this.message = message;
    }
}
