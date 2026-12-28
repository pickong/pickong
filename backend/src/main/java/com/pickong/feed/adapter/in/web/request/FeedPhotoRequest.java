package com.pickong.feed.adapter.in.web.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

/**
 * 게시물 사진 한 장과 그 사진에 붙인 장소 (#214)
 *
 * @param mediaFileId 업로드 확인을 마친 사진 id
 * @param placeId     장소 공개 id(UUID). 장소를 안 붙이면 null
 */
public record FeedPhotoRequest(
        @NotNull(message = "사진 id가 비어 있습니다.")
        @Positive(message = "사진 id가 올바르지 않습니다.")
        Long mediaFileId,
        @Pattern(regexp = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$",
                message = "장소 id 형식이 올바르지 않습니다.")
        String placeId) {
}
