package com.pickong.notification.domain;

import com.pickong.common.error.ErrorCode;
import lombok.Getter;

/** 알림 모듈 오류 코드. */
@Getter
public enum NotificationErrorCode implements ErrorCode {

    /** 없는 알림이거나 내 알림이 아님 (남의 알림은 있다는 것도 알리지 않음) */
    NOTIFICATION_NOT_FOUND(404, "알림을 찾을 수 없습니다."),

    /** 없는 기기이거나 내 기기가 아님 (#383) */
    DEVICE_NOT_FOUND(404, "기기를 찾을 수 없습니다."),

    /** FCM 토큰이 빠졌거나 비었거나 1,024자를 넘음 */
    INVALID_DEVICE_TOKEN(400, "푸시 토큰을 확인해 주세요."),

    /** 기기 종류가 WEB · IOS · ANDROID가 아님 */
    INVALID_DEVICE_PLATFORM(400, "기기 종류를 확인해 주세요.");

    private final int status;
    private final String message;

    NotificationErrorCode(int status, String message) {
        this.status = status;
        this.message = message;
    }
}
