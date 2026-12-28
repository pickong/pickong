package com.pickong.common.error;

import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.UnsatisfiedServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.stream.Collectors;

// 전체 컨트롤러에서 발생하는 예외를 한 곳에서 처리함. 응답 형식은 ErrorResponse {status, code, message}
// 응답 메시지에는 ErrorCode의 문구나 검증 메시지만 넣고, 예외 원문(입력값 · 클래스 이름이 들어 있음)은 넣지 않음
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    // BusinessException 발생 시 ErrorCode의 status, code, message로 응답
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ErrorResponse> handleBusinessException(BusinessException e) {
        return respond(e.getErrorCode());
    }

    // ── 400 입력값 오류 ──────────────────────────────────────────────

    // @Valid 검증 실패 시 400 INVALID_INPUT으로 응답 (필드별 오류 메시지를 이어 붙임)
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidationException(MethodArgumentNotValidException e) {
        String message = e.getBindingResult().getFieldErrors().stream()
                .map(FieldError::getDefaultMessage)
                .collect(Collectors.joining(", "));
        return respond(CommonErrorCode.INVALID_INPUT, message);
    }

    // @Validated 컨트롤러에서 @Min, @Max, @Positive 등 파라미터 검증 실패 시 400 INVALID_INPUT으로 응답 (위반 메시지를 이어 붙임)
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ErrorResponse> handleConstraintViolationException(ConstraintViolationException e) {
        String message = e.getConstraintViolations().stream()
                .map(v -> v.getMessage())
                .collect(Collectors.joining(", "));
        return respond(CommonErrorCode.INVALID_INPUT, message);
    }

    // @Validated가 없는 컨트롤러의 파라미터 검증 실패 시 400 INVALID_INPUT으로 응답 (위반 메시지를 이어 붙임)
    // 지금은 파라미터 검증을 쓰는 컨트롤러가 모두 @Validated라 나지 않지만, 빠뜨린 컨트롤러가 생겨도 같은 응답이 나가게 함
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ErrorResponse> handleHandlerMethodValidationException(HandlerMethodValidationException e) {
        String message = e.getAllErrors().stream()
                .map(MessageSourceResolvable::getDefaultMessage)
                .collect(Collectors.joining(", "));
        return respond(CommonErrorCode.INVALID_INPUT, message);
    }

    // 경로는 같고 params 조건으로 나뉜 컨트롤러 중 맞는 것이 없을 때 400 INVALID_INPUT으로 응답
    // 예: GET /search는 type 값마다 모듈이 받으므로(user · post · collection) type이 없거나 다른 값이면 여기로 옴 (common 5.20, #367)
    @ExceptionHandler(UnsatisfiedServletRequestParameterException.class)
    public ResponseEntity<ErrorResponse> handleUnsatisfiedParameterException(UnsatisfiedServletRequestParameterException e) {
        return respond(CommonErrorCode.INVALID_INPUT);
    }

    // 필수 요청 파라미터(@RequestParam의 required = true)가 빠졌을 때 400 INVALID_INPUT으로 응답
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ErrorResponse> handleMissingParameterException(MissingServletRequestParameterException e) {
        return respond(CommonErrorCode.INVALID_INPUT);
    }

    // 경로 변수 · 쿼리 파라미터를 선언한 타입으로 바꿀 수 없을 때 400 INVALID_INPUT으로 응답
    // 예: /conversations/abc (long), ?page=x (int), ?from=2026-13-01 (LocalDate), 없는 enum 값
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErrorResponse> handleTypeMismatchException(MethodArgumentTypeMismatchException e) {
        return respond(CommonErrorCode.INVALID_INPUT);
    }

    // @RequestBody를 읽을 수 없을 때 400 INVALID_INPUT으로 응답
    // 예: 깨진 JSON, 필드 타입이 틀림, 없는 enum 값, 본문 없음
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> handleMessageNotReadableException(HttpMessageNotReadableException e) {
        return respond(CommonErrorCode.INVALID_INPUT);
    }

    // ── 404 · 405 · 415 요청 경로 · 형식 오류 ────────────────────────

    // 요청한 경로에 맞는 API가 없을 때 404 NOT_FOUND로 응답 (로그인하지 않은 요청은 보안 필터가 먼저 401로 응답)
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ErrorResponse> handleNoResourceFoundException(NoResourceFoundException e) {
        return respond(CommonErrorCode.NOT_FOUND);
    }

    // 경로는 있지만 그 HTTP 메서드를 받지 않을 때 405 METHOD_NOT_ALLOWED로 응답
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ErrorResponse> handleMethodNotSupportedException(HttpRequestMethodNotSupportedException e) {
        return respond(CommonErrorCode.METHOD_NOT_ALLOWED);
    }

    // 본문의 Content-Type을 받지 않을 때 415 UNSUPPORTED_MEDIA_TYPE으로 응답 (예: JSON API에 text/plain)
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ErrorResponse> handleMediaTypeNotSupportedException(HttpMediaTypeNotSupportedException e) {
        return respond(CommonErrorCode.UNSUPPORTED_MEDIA_TYPE);
    }

    // ── 401 · 403 인증 · 인가 오류 ────────────────────────────────────

    // 컨트롤러 · 서비스에서 던진 인증 · 인가 예외는 응답을 만들지 않고 다시 던짐
    // Spring Security(ExceptionTranslationFilter)가 받아 로그인하지 않았으면 401 UNAUTHORIZED, 로그인했으면 403 FORBIDDEN으로 응답함
    // 이 핸들러가 없으면 아래 안전망에 잡혀 500이 됨
    @ExceptionHandler({AccessDeniedException.class, AuthenticationException.class})
    public void rethrowSecurityException(RuntimeException e) {
        throw e;
    }

    // ── 409 · 500 서버 · DB 오류 ─────────────────────────────────────

    // DB 무결성 오류 처리
    // UNIQUE 제약 위반(SQLState 23505)이면 409, 그 외(FK·NOT NULL 등)는 서버 버그이므로 로그를 남기고 500으로 응답
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponse> handleDataIntegrityViolationException(DataIntegrityViolationException e) {
        Throwable cause = e.getMostSpecificCause();
        if (cause instanceof java.sql.SQLException sqlEx && "23505".equals(sqlEx.getSQLState())) {
            return ResponseEntity
                    .status(409)
                    .body(new ErrorResponse(409, "DUPLICATE_REQUEST", "이미 처리된 요청입니다"));
        }
        log.error("DB 무결성 오류", e);
        return respond(CommonErrorCode.INTERNAL_SERVER_ERROR);
    }

    // 위에서 처리하지 않은 모든 예외 (안전망)
    // - 따로 처리하지 않은 Spring MVC 예외(406 등)는 Spring이 정한 상태 코드를 지킴. 4xx는 INVALID_INPUT 문구로 응답
    // - 그 외(불변식 위반 IllegalStateException, NPE 등)는 서버 버그이므로 스택을 로그로 남기고 500으로 응답
    // - 응답 상태를 직접 정하는 예외(ResponseStatusException 등)를 쓰게 되면
    //   이 안전망에 500으로 잡히지 않도록 위에 전용 핸들러를 먼저 추가할 것 (인증 · 인가 예외는 위에서 다시 던짐)
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnexpectedException(Exception e) {
        if (e instanceof org.springframework.web.ErrorResponse springError) {
            int status = springError.getStatusCode().value();
            if (status < 500) {
                return ResponseEntity
                        .status(status)
                        .body(new ErrorResponse(status, CommonErrorCode.INVALID_INPUT.getCode(), CommonErrorCode.INVALID_INPUT.getMessage()));
            }
        }
        log.error("처리되지 않은 예외", e);
        return respond(CommonErrorCode.INTERNAL_SERVER_ERROR);
    }

    private static ResponseEntity<ErrorResponse> respond(ErrorCode errorCode) {
        return ResponseEntity
                .status(errorCode.getStatus())
                .body(ErrorResponse.of(errorCode));
    }

    private static ResponseEntity<ErrorResponse> respond(ErrorCode errorCode, String message) {
        return ResponseEntity
                .status(errorCode.getStatus())
                .body(ErrorResponse.of(errorCode, message));
    }
}
