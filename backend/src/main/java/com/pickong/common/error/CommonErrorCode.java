package com.pickong.common.error;

import lombok.Getter;

/** 특정 모듈에 속하지 않는 공통 오류 (입력 검증, 인증 · 인가, 요청 경로 · 형식, 서버 오류). */
@Getter
public enum CommonErrorCode implements ErrorCode {

    INVALID_INPUT(400, "입력값을 확인해 주세요."),
    /** 로그인하지 않았거나 Access Token이 없거나 만료 · 위조됨. 프론트는 재발급을 한 번 시도합니다. */
    UNAUTHORIZED(401, "로그인이 필요합니다."),
    /** 로그인했지만 권한이 없음 (예: 다른 사람의 게시물 수정) */
    FORBIDDEN(403, "권한이 없습니다."),
    /** 상태를 바꾸는 요청에 CSRF 토큰이 없거나 맞지 않음. 프론트는 XSRF-TOKEN 쿠키를 다시 읽어 한 번 재시도합니다. */
    INVALID_CSRF_TOKEN(403, "요청을 확인할 수 없습니다. 페이지를 새로고침한 뒤 다시 시도해 주세요."),
    /** 차단된 IP에서 관리자 화면 · 로그인 요청 (#502). 회원 API에는 쓰지 않습니다 */
    ADMIN_IP_BLOCKED(403, "이 IP에서는 관리자 화면을 쓸 수 없습니다."),
    /** 요청한 경로에 맞는 API가 없음 (NoResourceFoundException) */
    NOT_FOUND(404, "요청한 주소를 찾을 수 없습니다."),
    /** 경로는 있지만 그 HTTP 메서드를 받지 않음 (HttpRequestMethodNotSupportedException) */
    METHOD_NOT_ALLOWED(405, "지원하지 않는 요청입니다."),
    /** 본문의 Content-Type을 받지 않음. 예: JSON API에 text/plain (HttpMediaTypeNotSupportedException) */
    UNSUPPORTED_MEDIA_TYPE(415, "지원하지 않는 요청 형식입니다."),
    TOO_MANY_REQUESTS(429, "잠시 후 다시 시도해 주세요."),
    /** 예상하지 못한 서버 오류. 원인은 로그로만 남기고 응답에는 넣지 않습니다 */
    INTERNAL_SERVER_ERROR(500, "서버 오류가 발생했습니다");

    private final int status;
    private final String message;

    CommonErrorCode(int status, String message) {
        this.status = status;
        this.message = message;
    }
}
