package com.pickong.creator.adapter.in.web;

import com.pickong.common.error.CommonErrorCode;
import com.pickong.common.error.ErrorResponse;
import com.pickong.creator.adapter.in.web.admin.AdminCreatorApplicationController;
import com.pickong.creator.domain.CreatorDomainException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

// GlobalExceptionHandler의 안전망(Exception)이 먼저 잡으면 아래 핸들러가 실행되지 않으므로 순서를 앞에 둠
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(assignableTypes = {CreatorController.class, AdminCreatorApplicationController.class})
public class CreatorHttpExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(CreatorHttpExceptionHandler.class);

    @ExceptionHandler(HttpMessageNotReadableException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ErrorResponse unreadableBody() {
        return ErrorResponse.of(CommonErrorCode.INVALID_INPUT);
    }

    @ExceptionHandler(CreatorDomainException.class)
    public ResponseEntity<ErrorResponse> invariantFailure(CreatorDomainException exception) {
        log.error("크리에이터 데이터 무결성 오류 ({})", exception.getReason());
        return ResponseEntity.internalServerError()
                .body(new ErrorResponse(500, "INTERNAL_SERVER_ERROR", "서버 오류가 발생했습니다"));
    }
}
