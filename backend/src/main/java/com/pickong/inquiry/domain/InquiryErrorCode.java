package com.pickong.inquiry.domain;

import com.pickong.common.error.ErrorCode;

/** 문의 모듈 오류 코드 */
public enum InquiryErrorCode implements ErrorCode {

    VOC_IMPROVEMENT_NOT_FOUND(404, "개선 과제를 찾을 수 없습니다."),
    /** 없는 문의이거나 남의 문의 */
    INQUIRY_NOT_FOUND(404, "문의를 찾을 수 없습니다."),
    /** 접수 상태가 아닌 문의를 취소하려 함 */
    INQUIRY_NOT_CANCELLABLE(409, "접수 중인 문의만 취소할 수 있습니다."),
    /** 접수 상태가 아닌 문의를 처리하려 함 */
    INQUIRY_NOT_RESOLVABLE(409, "접수 중인 문의만 처리할 수 있습니다.");

    private final int status;
    private final String message;

    InquiryErrorCode(int status, String message) {
        this.status = status;
        this.message = message;
    }

    @Override
    public int getStatus() {
        return status;
    }

    @Override
    public String getMessage() {
        return message;
    }
}
