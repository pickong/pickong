package com.pickong.conversation.domain;

import com.pickong.common.error.ErrorCode;
import lombok.Getter;

/** 대화(conversation) 모듈 오류 코드. */
@Getter
public enum ConversationErrorCode implements ErrorCode {

    /** 없는 대화방이거나, 참여하지 않았거나 나간 대화방 (참여하지 않은 대화방은 있다는 것도 알리지 않음) */
    CONVERSATION_NOT_FOUND(404, "대화를 찾을 수 없습니다."),
    /** 나와의 1:1 대화방을 열려고 함 */
    SELF_CONVERSATION_NOT_ALLOWED(400, "나에게는 메시지를 보낼 수 없습니다."),
    /** 읽음 위치로 보낸 메시지가 이 대화방에 없거나, 내가 볼 수 없는 메시지 */
    MESSAGE_NOT_FOUND(404, "메시지를 찾을 수 없습니다."),
    /** 본문이 비어 있거나 공백뿐 */
    EMPTY_MESSAGE(400, "메시지를 입력해 주세요."),
    /** 본문이 2,000자(코드 포인트)를 넘음 */
    MESSAGE_TOO_LONG(400, "메시지는 2,000자까지 보낼 수 있습니다."),
    /** 모르는 첨부 종류 */
    ATTACHMENT_NOT_SUPPORTED(400, "보낼 수 없는 첨부입니다."),
    /** 보낼 장소가 없거나, 지워졌거나, 공개 장소가 아님 (#236) */
    PLACE_NOT_FOUND(404, "장소를 찾을 수 없습니다."),
    /** 보낼 게시물이 없거나, 지워졌거나, 보내는 사람이 볼 수 없음 (#241) */
    POST_NOT_FOUND(404, "게시물을 찾을 수 없습니다."),
    // 사진 한 장은 메시지 하나에만 (UNIQUE attachment_media_id)
    MESSAGE_IMAGE_IN_USE(409, "이미 보낸 사진입니다. 사진을 새로 올려 주세요."),
    /** 그룹 이름이 비었거나 20자를 넘음 */
    INVALID_GROUP_TITLE(400, "채팅방 이름은 1~20자로 입력해 주세요."),
    /** 그룹을 만들 때 나를 빼고 2명 미만 */
    GROUP_TOO_SMALL(400, "그룹 채팅은 나를 포함해 3명 이상이어야 합니다."),
    /** 그룹 인원이 10명을 넘게 됨 */
    GROUP_FULL(409, "그룹 채팅은 10명까지 참여할 수 있습니다."),
    /** 1:1 대화방에 그룹 기능(이름 · 사진 변경 · 초대)을 요청함 */
    NOT_A_GROUP(400, "그룹 채팅에서만 할 수 있습니다."),
    /** 그룹 대표 사진이 없음 (사진 열기) */
    GROUP_IMAGE_NOT_FOUND(404, "채팅방 사진이 없습니다."),
    /**
     * 나를 차단한 회원과 새 1:1을 열거나 그룹에 초대함 (#256). 없는 회원처럼 알리려고 user 모듈의 USER_NOT_FOUND와 같은
     * 코드 · 상태 · 문구를 씀 (다른 모듈의 domain 오류 코드는 쓰지 않음, backend 6.1)
     */
    USER_NOT_FOUND(404, "사용자를 찾을 수 없습니다"),
    /** 내가 차단한 회원과 새 1:1을 열거나, 1:1에서 보내거나, 그룹에 초대함 (#256). 상대가 나를 차단했으면 이 코드를 쓰지 않음 */
    CANNOT_CHAT_BLOCKED(409, "차단한 회원과는 대화할 수 없습니다. 차단을 해제한 뒤 다시 시도해 주세요.");

    private final int status;
    private final String message;

    ConversationErrorCode(int status, String message) {
        this.status = status;
        this.message = message;
    }
}
