package com.pickong.plan.domain;

import com.pickong.common.error.ErrorCode;
import lombok.Getter;

/** 일정(plan) 모듈 오류 코드. 화면은 message를 그대로 표시합니다. */
@Getter
public enum PlanErrorCode implements ErrorCode {

    /** 제목이 없거나 공백뿐 */
    PLAN_TITLE_REQUIRED(400, "일정 제목을 입력해 주세요."),
    /** 제목이 Plan.MAX_TITLE_LENGTH(40자)를 넘음 */
    PLAN_TITLE_TOO_LONG(400, "일정 제목은 40자까지 쓸 수 있습니다."),
    /** 날짜가 없거나 YYYY-MM-DD가 아님 */
    INVALID_PLAN_DATE(400, "일정 날짜를 확인해 주세요."),
    /** 지역이 Plan.MAX_REGION_LENGTH(30자)를 넘음 */
    PLAN_REGION_TOO_LONG(400, "지역은 30자까지 쓸 수 있습니다."),
    /** 메모가 Plan.MAX_MEMO_LENGTH(100자)를 넘음 */
    PLAN_MEMO_TOO_LONG(400, "동행자 · 메모는 100자까지 쓸 수 있습니다."),
    /** 고정 시간이 HH:mm이 아님 */
    INVALID_FIXED_TIME(400, "고정 시간 형식이 올바르지 않습니다."),
    /** 장소 id가 없음 */
    PLAN_PLACE_REQUIRED(400, "일정에 넣을 장소를 골라 주세요."),
    /** 같은 장소를 두 번 넣음 */
    DUPLICATE_PLAN_PLACE(400, "같은 장소는 일정에 한 번만 넣을 수 있습니다."),
    /** 장소가 Plan.MAX_ITEMS(30곳)를 넘음 */
    TOO_MANY_PLAN_ITEMS(400, "일정에는 장소를 30곳까지 넣을 수 있습니다."),
    /** PLANNING · UPCOMING이 아님 (DONE은 방문 기록으로만 됨) */
    INVALID_PLAN_STATUS(400, "일정 상태를 확인해 주세요."),
    /** 장소 없이 계획 완료 · 방문 기록 */
    EMPTY_PLAN(400, "일정에 장소를 1곳 이상 넣어 주세요."),
    /** 방문 기록에서 보낸 항목 id가 이 일정의 장소가 아님 */
    PLAN_ITEM_NOT_FOUND(400, "일정에 없는 장소입니다. 새로고침한 뒤 다시 시도해 주세요."),
    /**
     * 장소 공개 id 형식이 틀림. 없는 장소 · 삭제된 장소 · 남의 비공개 장소는 place 모듈(PlaceLinkUseCase)이 같은 코드로 거절합니다.
     */
    PLACE_NOT_FOUND(404, "장소를 찾을 수 없습니다."),
    /** 없거나 남의 일정 (일정은 본인만 볼 수 있어 있다는 사실도 드러내지 않음) */
    PLAN_NOT_FOUND(404, "일정을 찾을 수 없습니다."),
    /** 다녀온 일정의 순서 · 고정 시간 · 상태를 바꾸려 함. 다녀온 곳은 방문 기록으로 고침 */
    PLAN_DONE(409, "다녀온 일정은 방문 기록에서 고칠 수 있습니다.");

    private final int status;
    private final String message;

    PlanErrorCode(int status, String message) {
        this.status = status;
        this.message = message;
    }
}
