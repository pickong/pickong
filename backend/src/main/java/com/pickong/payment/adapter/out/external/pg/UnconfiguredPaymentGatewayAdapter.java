package com.pickong.payment.adapter.out.external.pg;

import com.pickong.payment.application.port.out.GatewayApproval;
import com.pickong.payment.application.port.out.GatewayCancellation;
import com.pickong.payment.application.port.out.GatewayInquiry;
import com.pickong.payment.application.port.out.PaymentGatewayPort;

/** 시크릿 키가 없으면 승인을 성공으로 처리하지 않습니다. 테스트는 이 구현을 대체합니다. */
public class UnconfiguredPaymentGatewayAdapter implements PaymentGatewayPort {
    @Override
    public GatewayApproval approve(String orderId, String paymentKey, int amount) {
        return GatewayApproval.rejected("PG_NOT_CONFIGURED", "결제 사업자가 설정되지 않았습니다.");
    }

    @Override
    public GatewayCancellation cancel(String paymentKey, String orderId, int amount, String reason) {
        return GatewayCancellation.unknown("PG_NOT_CONFIGURED");
    }

    @Override
    public GatewayInquiry cancelRefund(String paymentKey, int originalAmount, long refundId) {
        return GatewayInquiry.unknown("PG_NOT_CONFIGURED");
    }

    @Override
    public GatewayInquiry inquireByPaymentKey(String paymentKey) {
        return GatewayInquiry.unknown("PG_NOT_CONFIGURED");
    }

    @Override
    public GatewayInquiry inquireByOrderId(String orderId) {
        return GatewayInquiry.unknown("PG_NOT_CONFIGURED");
    }
}
