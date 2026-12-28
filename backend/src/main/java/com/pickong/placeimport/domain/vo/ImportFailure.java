package com.pickong.placeimport.domain.vo;

/**
 * 작업 실패 사유. 이름이 import_jobs.failure_code에 저장되고, message를 화면에 그대로 보여 줍니다.
 *
 * @see com.pickong.placeimport.domain.policy.ImportRetryPolicy
 */
public enum ImportFailure {

    /** 내부 · 사설 주소이거나 http(s)가 아닌 주소로 이어짐 (SSRF 차단) */
    SOURCE_BLOCKED("가져올 수 없는 주소입니다.", false),
    /** 연결 실패 · 시간 초과 · 5xx */
    SOURCE_UNREACHABLE("링크를 열 수 없습니다. 잠시 후 다시 시도하거나 본문을 직접 붙여넣어 주세요.", true),
    /** 404 · 403 · 410 등 (로그인 필요 · 비공개 · 삭제된 글) */
    SOURCE_NOT_FOUND("글을 열 수 없습니다. 로그인이 필요하거나 비공개인 글이면 본문을 직접 붙여넣어 주세요.", false),
    /** HTML이 아님 (이미지 · PDF 등) 또는 너무 큼 */
    SOURCE_NOT_SUPPORTED("웹페이지가 아니라서 가져올 수 없습니다. 본문을 직접 붙여넣어 주세요.", false),
    /** 본문이 비었거나 너무 짧음 (JS로만 그리는 페이지 등) */
    CONTENT_EMPTY("본문을 찾지 못했습니다. 본문을 직접 붙여넣어 주세요.", false),
    /** LLM 서버가 붐빔 (503 과부하 · 429 호출 한도). 기다렸다가 여러 번 다시 해 봅니다 (ImportRetryPolicy) */
    EXTRACTION_BUSY("AI 분석 서버가 붐빕니다. 잠시 후 다시 시도해 주세요.", true),
    /** LLM 호출 실패 (그 밖의 5xx · 시간 초과 · 응답 형식 오류) */
    EXTRACTION_FAILED("장소를 분석하지 못했습니다. 잠시 후 다시 시도해 주세요.", true),
    /** LLM 키가 없거나 거절됨. 다시 해도 같으므로 재시도하지 않음 */
    EXTRACTION_UNAVAILABLE("지금은 장소를 분석할 수 없습니다. 잠시 후 다시 시도해 주세요.", false),
    /** 오래 멈춘 작업을 정리함 (서버 재시작 · 실행 대기열이 가득 참) */
    TIMEOUT("분석이 너무 오래 걸려 멈췄습니다. 다시 시도해 주세요.", false),
    /** 예상하지 못한 오류 */
    UNKNOWN("가져오는 중에 문제가 생겼습니다. 잠시 후 다시 시도해 주세요.", false);

    private final String message;
    private final boolean retryable;

    ImportFailure(String message, boolean retryable) {
        this.message = message;
        this.retryable = retryable;
    }

    public String message() {
        return message;
    }

    /** 같은 단계를 잠시 뒤 다시 하면 성공할 수 있는지 */
    public boolean retryable() {
        return retryable;
    }
}
