package com.pickong.user.domain;

import com.pickong.common.error.ErrorCode;
import lombok.Getter;

/** 회원(user) 모듈 오류 코드. */
@Getter
public enum UserErrorCode implements ErrorCode {

    /** 아이디 형식이 맞지 않음 */
    INVALID_USERNAME(400, "아이디는 영문으로 시작하는 3~20자로, 영문 소문자 · 숫자 · 밑줄(_) · 마침표(.)만 쓸 수 있습니다."),
    /** 이미 다른 회원이 쓰거나 예약어인 아이디 */
    USERNAME_TAKEN(409, "이미 사용 중인 아이디입니다."),
    /** 이름이 너무 김 */
    INVALID_NAME(400, "이름은 20자까지 쓸 수 있습니다."),
    /** 소개가 너무 김 */
    INVALID_BIO(400, "소개는 150자까지 쓸 수 있습니다."),
    /** 활동 지역이 너무 김 */
    INVALID_REGION(400, "활동 지역은 20자까지 쓸 수 있습니다."),
    /** 마지막 아이디 변경 후 14일이 지나지 않음. 다음 변경 가능 시각은 GET /me의 usernameChangeableAt */
    USERNAME_CHANGE_TOO_SOON(409, "아이디는 14일에 한 번만 바꿀 수 있습니다."),
    /** 가입 이메일이 이미 다른 회원에게 있음 (1인 1계정) */
    EMAIL_ALREADY_REGISTERED(409, "이미 가입된 이메일입니다."),
    /** 탈퇴 사유가 없거나 모르는 값, 또는 '기타'인데 내용이 없음 · 내용이 너무 김 */
    INVALID_WITHDRAWAL_REASON(400, "탈퇴 사유를 확인해 주세요."),
    /** 탈퇴를 신청할 수 없는 상태 (정지 · 이미 탈퇴 중) */
    WITHDRAWAL_NOT_ALLOWED(409, "지금은 탈퇴를 신청할 수 없는 계정입니다."),
    /** 탈퇴 중이 아니거나 30일이 지나 탈퇴를 취소할 수 없음 */
    WITHDRAWAL_NOT_CANCELLABLE(409, "탈퇴를 취소할 수 있는 기간이 지났습니다."),
    INVALID_SUSPENSION_PERIOD(400, "정지 종료 시각을 확인해 주세요."),
    USER_SANCTION_NOT_ALLOWED(409, "제재할 수 없는 계정 상태입니다."),
    USER_ALREADY_RESTRICTED(409, "이미 이용이 제한된 계정입니다."),
    USER_STATUS_CONFLICT(409, "계정 상태가 변경되었습니다. 다시 확인해 주세요."),
    /** 관심사 코드가 목록에 없거나 null이거나 같은 코드를 두 번 보냄 (#595) */
    INVALID_INTEREST(400, "관심사를 다시 골라 주세요."),
    /** 관심사 묶음별 개수가 맞지 않음. 장소 취향은 1~3개, 나머지는 3개까지 (#595) */
    INTEREST_COUNT_OUT_OF_RANGE(400, "관심사 개수를 확인해 주세요. 좋아하는 곳은 1~3개, 나머지는 3개까지 고를 수 있습니다."),
    /** 사용자를 찾을 수 없음 */
    USER_NOT_FOUND(404, "사용자를 찾을 수 없습니다");

    private final int status;
    private final String message;

    UserErrorCode(int status, String message) {
        this.status = status;
        this.message = message;
    }
}
