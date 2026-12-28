package com.pickong.media.domain;

import com.pickong.common.error.ErrorCode;
import lombok.Getter;

@Getter
public enum MediaErrorCode implements ErrorCode {

    MEDIA_TYPE_NOT_ALLOWED(400, "jpg, png, webp 사진만 올릴 수 있습니다."),
    MEDIA_TOO_LARGE(400, "사진은 10MB까지 올릴 수 있습니다."),
    // 남의 사진 id도 같은 응답을 줘서 있다는 사실을 숨김
    MEDIA_NOT_FOUND(404, "사진을 찾을 수 없습니다."),
    MEDIA_NOT_UPLOADED(400, "사진 업로드가 끝나지 않았습니다. 다시 올려 주세요."),
    MEDIA_FILE_MISMATCH(400, "올린 파일이 요청한 형식이나 크기와 다릅니다. 다시 올려 주세요."),
    // 게시물 사진의 긴 변이 ImageDimensions.MAX_EDGE(4096px)를 넘음 (픽셀 폭탄 방지, #182)
    MEDIA_IMAGE_TOO_LARGE(400, "사진의 가로나 세로가 너무 큽니다. 4096px 이하로 줄여서 올려 주세요."),
    MEDIA_UPLOAD_FAILED(409, "실패한 업로드입니다. 사진을 새로 올려 주세요."),
    // 게시물용 사진을 채팅에 보내는 것처럼 다른 용도로 올린 사진 (저장소가 달라 쓸 수 없음)
    MEDIA_PURPOSE_MISMATCH(400, "이 사진은 여기에 쓸 수 없습니다. 사진을 다시 올려 주세요."),
    // 게시물에 붙어 있는 사진은 지울 수 없음 (지우면 게시물 사진이 깨짐, #172)
    MEDIA_IN_USE(409, "게시물에 붙어 있는 사진은 지울 수 없습니다. 게시물에서 먼저 빼 주세요."),
    // 처리 대기 신고의 증거 사진 (#362). 작성자에게 신고 여부가 드러나지 않게 이유를 말하지 않음
    MEDIA_NOT_DELETABLE(409, "지금은 이 사진을 지울 수 없습니다."),
    // 업로드 주소 발급 횟수 초과 (#354). 접두사 MEDIA_를 붙이지 않음: 프론트는 MEDIA_* 오류면 올린 사진을 버리고 다시 올림
    UPLOAD_LIMIT_EXCEEDED(429, "사진을 너무 많이 올렸습니다. 잠시 후 다시 시도해 주세요."),
    // 저장소 설정값이 없는 서버. 쓸 수 없는 Presigned URL을 내주지 않으려고 발급 전에 막음
    MEDIA_STORAGE_UNAVAILABLE(503, "지금은 사진을 올릴 수 없습니다. 잠시 후 다시 시도해 주세요.");

    private final int status;
    private final String message;

    MediaErrorCode(int status, String message) {
        this.status = status;
        this.message = message;
    }
}
