package com.pickong.payment.adapter.in.web.request;

import com.pickong.payment.domain.vo.PaymentPurpose;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record PreparePaymentRequest(
        @NotNull(message = "결제 목적은 필수입니다.") PaymentPurpose purpose,
        @NotBlank(message = "결제 대상은 필수입니다.") String targetId) {
}
