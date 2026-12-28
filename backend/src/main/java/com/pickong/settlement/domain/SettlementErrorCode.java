package com.pickong.settlement.domain;

import com.pickong.common.error.ErrorCode;
import lombok.Getter;

@Getter
public enum SettlementErrorCode implements ErrorCode {
    SETTLEMENT_ZONE_REQUIRED(503, "정산 기준 시간대를 설정한 뒤 마감할 수 있습니다."),
    SETTLEMENT_PERIOD_OPEN(409, "아직 마감할 수 없는 정산 대상 월입니다."),
    SETTLEMENT_PERIOD_OUT_OF_ORDER(409, "이 판매자의 더 최근 정산이 이미 마감됐습니다."),
    SETTLEMENT_NOT_FOUND(404, "정산을 찾을 수 없습니다."),
    SETTLEMENT_CREATOR_NOT_FOUND(404, "크리에이터 판매 기록을 찾을 수 없습니다."),
    NOT_CREATOR(403, "활성 크리에이터만 수익을 조회할 수 있습니다."),
    SETTLEMENT_STATE_CONFLICT(409, "현재 정산 상태에서는 이 작업을 할 수 없습니다."),
    SETTLEMENT_PAYOUT_UNAVAILABLE(409, "지급 정책과 증빙 기준이 확정된 뒤 처리할 수 있습니다.");

    private final int status;
    private final String message;

    SettlementErrorCode(int status, String message) {
        this.status = status;
        this.message = message;
    }
}
