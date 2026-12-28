package com.pickong.feed.adapter.in.web.request;

import com.pickong.feed.domain.model.FeedItemType;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

/**
 * 게시물 항목 하나 (#308): 사진 또는 텍스트
 * <pre>
 * 사진     { "type": "PHOTO", "mediaFileId": 101, "placeId": "장소 UUID", "caption": "한마디" }
 * 텍스트 { "type": "NOTE",  "placeId": "장소 UUID", "text": "텍스트 내용" }
 * </pre>
 *
 * @param type        PHOTO 또는 NOTE
 * @param mediaFileId 사진만: 업로드 확인을 마친 사진 id
 * @param placeId     장소 공개 id(UUID). 안 붙이면 null
 * @param caption     사진만: 한마디 (본문 나누기를 켰을 때만, 비어도 됨)
 * @param text        텍스트만: 텍스트 내용 (필수, 도메인이 확인)
 */
public record FeedItemRequest(
        @NotNull(message = "항목 종류(PHOTO · NOTE)가 비어 있습니다.")
        FeedItemType type,
        @Positive(message = "사진 id가 올바르지 않습니다.")
        Long mediaFileId,
        @Pattern(regexp = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$",
                message = "장소 id 형식이 올바르지 않습니다.")
        String placeId,
        String caption,
        String text) {

    /** 사진은 사진 id가 있고 text가 없음, 텍스트는 사진 id · caption이 없음 (종류에 안 맞는 값을 말없이 버리지 않음) */
    @AssertTrue(message = "사진은 mediaFileId · caption을, 텍스트는 text를 보내 주세요.")
    private boolean isShapeValid() {
        if (type == null) {
            return true;
        }
        return type == FeedItemType.PHOTO
                ? mediaFileId != null && text == null
                : mediaFileId == null && caption == null;
    }

    /** 사진이면 caption, 텍스트이면 text */
    String itemText() {
        return type == FeedItemType.PHOTO ? caption : text;
    }
}
