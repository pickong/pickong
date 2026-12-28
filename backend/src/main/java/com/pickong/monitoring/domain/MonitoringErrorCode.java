package com.pickong.monitoring.domain;

import com.pickong.common.error.ErrorCode;
import lombok.Getter;

@Getter
public enum MonitoringErrorCode implements ErrorCode {

    API_USAGE_NOT_FOUND(404, "사용량을 관리하는 API를 찾을 수 없습니다.");

    private final int status;
    private final String message;

    MonitoringErrorCode(int status, String message) {
        this.status = status;
        this.message = message;
    }
}
