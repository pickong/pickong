package com.pickong.inquiry.adapter.in.web.request;

import com.pickong.inquiry.domain.vo.InquiryType;
import jakarta.validation.constraints.NotNull;

/** 문의 접수 요청. 내용 규칙(공백, 2,000자)은 도메인에서 검사 */
public record CreateInquiryRequest(@NotNull(message = "문의 유형은 필수입니다.") InquiryType type, String content) {
}
