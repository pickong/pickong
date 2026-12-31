package com.pickong.analytics.adapter.in.web;

import com.pickong.analytics.application.port.in.VisitUseCase;
import com.pickong.common.security.CurrentUser;
import com.pickong.common.security.LoginUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class VisitController {

    private final VisitUseCase visits;

    public VisitController(VisitUseCase visits) {
        this.visits = visits;
    }

    /** 비로그인도 남김. 회원 id는 본문이 아니라 로그인 정보에서만 가져옴 */
    @PostMapping("/visits")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void record(@CurrentUser(required = false) LoginUser viewer, @RequestBody @Valid VisitRequest request) {
        visits.record(request.visitorId(), viewer == null ? null : viewer.userId(), request.source());
    }

    public record VisitRequest(
            @NotNull(message = "visitorId는 필수입니다.") UUID visitorId,
            @Size(max = 200, message = "source는 200자 이하여야 합니다.") String source) {
    }
}
