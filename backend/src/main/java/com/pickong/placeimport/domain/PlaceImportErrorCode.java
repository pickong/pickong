package com.pickong.placeimport.domain;

import com.pickong.common.error.ErrorCode;
import lombok.Getter;

/**
 * 링크 가져오기 요청 오류 (HTTP 응답). 화면은 message를 그대로 표시합니다.
 * 작업이 시작된 뒤의 실패는 응답 오류가 아니라 작업의 실패 사유({@link com.pickong.placeimport.domain.vo.ImportFailure})입니다.
 */
@Getter
public enum PlaceImportErrorCode implements ErrorCode {

    /** 링크와 텍스트가 모두 비어 있음 */
    IMPORT_SOURCE_REQUIRED(400, "링크나 텍스트를 입력해 주세요."),
    /** 링크와 텍스트를 함께 보냄 */
    IMPORT_SOURCE_CONFLICT(400, "링크와 텍스트 중 하나만 보내 주세요."),
    /** http(s) 주소가 아니거나 너무 김 */
    INVALID_IMPORT_URL(400, "링크 형식을 확인해 주세요. (https://로 시작)"),
    /** 붙여넣은 텍스트가 너무 김 (ImportLimits.maxTextLength) */
    IMPORT_TEXT_TOO_LONG(400, "텍스트는 20,000자까지 붙여넣을 수 있습니다."),
    /** 없거나 남의 작업 (남의 것이 있다는 사실도 드러내지 않음) */
    IMPORT_JOB_NOT_FOUND(404, "가져오기 작업을 찾을 수 없습니다."),
    /** 진행 중인 작업이 너무 많음 (ImportLimits.maxRunningPerUser) */
    IMPORT_ALREADY_RUNNING(429, "진행 중인 가져오기가 끝난 뒤 다시 시도해 주세요."),
    /** 하루 요청 수를 넘음 (ImportLimits.dailyLimitPerUser). 같은 링크 결과를 재사용한 요청은 세지 않음 */
    IMPORT_DAILY_LIMIT(429, "오늘은 더 가져올 수 없습니다. 내일 다시 시도해 주세요.");

    private final int status;
    private final String message;

    PlaceImportErrorCode(int status, String message) {
        this.status = status;
        this.message = message;
    }
}
