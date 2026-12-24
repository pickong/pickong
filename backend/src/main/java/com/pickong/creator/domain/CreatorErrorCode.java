package com.pickong.creator.domain;

import com.pickong.common.error.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum CreatorErrorCode implements ErrorCode {
    CREATOR_APPLICATION_NOT_FOUND(404, "크리에이터 신청을 찾을 수 없습니다."),
    CREATOR_APPLICATION_NOT_ALLOWED(409, "현재 계정 상태에서는 신청할 수 없습니다."),
    ALREADY_PENDING(409, "이미 심사 중인 신청이 있습니다."),
    ALREADY_CREATOR(409, "이미 크리에이터 자격이 있습니다."),
    CREATOR_APPLICATION_NOT_REVIEWABLE(409, "현재 이 신청을 심사할 수 없습니다."),
    ALREADY_REVIEWED(409, "이미 심사한 신청입니다."),
    CREATOR_NOT_FOUND(404, "크리에이터를 찾을 수 없습니다."),
    CREATOR_GRADE_NOT_FOUND(404, "크리에이터 등급을 찾을 수 없습니다."),
    CREATOR_GRADE_NAME_TAKEN(409, "이미 같은 이름의 등급이 있습니다."),
    CREATOR_GRADE_NOT_ASSIGNABLE(409, "승인된 활동 크리에이터에게만 등급을 부여할 수 있습니다."),
    INVALID_CREATOR_FEE_RATE(400, "수수료율은 0~1 사이의 소수 둘째 자리까지 입력해 주세요."),
    PAYOUT_ACCOUNT_REQUIRED(409, "정산 계좌를 먼저 등록해 주세요."),
    PAYOUT_ACCOUNT_NOT_FOUND(404, "등록된 정산 계좌가 없습니다."),
    DEFAULT_CREATOR_GRADE_NOT_FOUND(500, "기본 크리에이터 등급을 찾을 수 없습니다."),
    PAYOUT_ACCOUNT_UNAVAILABLE(500, "정산 계좌를 처리할 수 없습니다.");

    private final int status;
    private final String message;
}
