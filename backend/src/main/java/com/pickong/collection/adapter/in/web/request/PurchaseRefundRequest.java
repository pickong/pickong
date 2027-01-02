package com.pickong.collection.adapter.in.web.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record PurchaseRefundRequest(
        @NotNull(message = "환불 사유는 필수입니다.")
        @Pattern(regexp = "WRONG_PURCHASE|NOT_AS_DESCRIBED|CLOSED_PLACES|DUPLICATE|ETC",
                message = "환불 사유를 확인해 주세요.")
        String reason,
        @Size(max = 300, message = "자세한 내용은 300자 이하여야 합니다.") String detail) {

    public PurchaseRefundRequest {
        detail = detail == null ? "" : detail;
    }
}
