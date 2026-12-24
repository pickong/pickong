package com.pickong.feed.adapter.in.web.request;

import com.pickong.common.domain.Visibility;
import java.util.List;
import com.pickong.feed.application.dto.CreateFeedCommand;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;

@Getter
public class CreateFeedRequest {
    // 게시물 전체 본문. 본문 나누기를 끄면 필수, 켜면 선택 (#308)
    private String content;
    @NotNull(message = "공개 범위는 필수입니다.")
    private Visibility visibility;
    // 본문 나누기 (#308): 켜면 사진마다 한마디(caption)을 쓸 수 있음. 안 보내면 끔
    private Boolean splitContent;
    // 사진 · 텍스트 (보여 줄 순서, #308). 사진 10장 · 텍스트 10개는 도메인이 따로 셈
    @Size(max = 20, message = "사진과 텍스트는 합쳐서 20개까지 넣을 수 있습니다.")
    private List<@NotNull(message = "항목이 비어 있습니다.") @Valid FeedItemRequest> items;
    // 예전 형식(장소 없이 사진만). 최대 10장, null 항목은 받지 않음
    @Size(max = 10, message = "사진은 10장까지 올릴 수 있습니다.")
    private List<@NotNull(message = "사진 id가 비어 있습니다.") Long> mediaFileIds;
    // 예전 형식: 사진 + 사진별 장소 (#214)
    @Size(max = 10, message = "사진은 10장까지 올릴 수 있습니다.")
    private List<@NotNull(message = "사진 정보가 비어 있습니다.") @Valid FeedPhotoRequest> photos;

    // 여러 형식을 함께 보내면 어느 쪽을 써야 할지 몰라 거절함
    @AssertTrue(message = "items · photos · mediaFileIds는 함께 보낼 수 없습니다.")
    private boolean isSingleItemInput() {
        return FeedItemInputs.inputCount(items, photos, mediaFileIds) <= 1;
    }

    // 본문 나누기를 끄면 게시물 본문 필수 (켜면 선택이고, 글이 하나는 있는지는 도메인 Feed가 확인)
    @AssertTrue(message = "내용은 필수입니다.")
    private boolean isContentPresent() {
        return isSplit() || (content != null && !content.isBlank());
    }

    private boolean isSplit() {
        return Boolean.TRUE.equals(splitContent);
    }

    // userId는 요청 본문에서 받지 않고 SecurityContext의 인증된 사용자로 채움
    public CreateFeedCommand toCommand(Long userId) {
        return new CreateFeedCommand(userId, content, visibility, isSplit(), FeedItemInputs.from(items, photos, mediaFileIds));
    }
}
