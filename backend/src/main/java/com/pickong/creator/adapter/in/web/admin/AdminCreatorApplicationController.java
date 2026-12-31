package com.pickong.creator.adapter.in.web.admin;

import com.pickong.common.error.BusinessException;
import com.pickong.common.error.CommonErrorCode;
import com.pickong.common.error.ErrorResponse;
import com.pickong.common.security.AdminPrincipal;
import com.pickong.common.security.CurrentAdmin;
import com.pickong.creator.application.port.in.CreatorReviewUseCase;
import com.pickong.creator.application.port.in.CreatorReviewUseCase.ApplicationList;
import com.pickong.creator.application.port.in.CreatorReviewUseCase.ReviewCommand;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.transaction.TransactionException;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/admin/creators/apply")
public class AdminCreatorApplicationController {

    private static final Logger log = LoggerFactory.getLogger(AdminCreatorApplicationController.class);
    private final CreatorReviewUseCase reviews;

    public AdminCreatorApplicationController(CreatorReviewUseCase reviews) {
        this.reviews = reviews;
    }

    @GetMapping
    public List<AdminCreatorApplicationResponse> list(@CurrentAdmin AdminPrincipal admin,
            @RequestParam MultiValueMap<String, String> query) {
        return reviews.applications(admin.adminId(), parseStatus(query.get("status"))).stream()
                .map(AdminCreatorApplicationResponse::from).toList();
    }

    @GetMapping("/count")
    public PendingCreatorApplicationCountResponse count(@CurrentAdmin AdminPrincipal admin) {
        return new PendingCreatorApplicationCountResponse(reviews.pendingCount(admin.adminId()));
    }

    @PatchMapping(value = "/{applicationId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AdminCreatorApplicationResponse review(@CurrentAdmin AdminPrincipal admin, @PathVariable String applicationId,
            @RequestBody String body) {
        UUID id = publicId(applicationId);
        var request = ReviewCreatorApplicationRequest.parse(body);
        return AdminCreatorApplicationResponse.from(reviews.reviewWithApplicant(admin.adminId(),
                new ReviewCommand(id, request.approve(), request.rejectReason())));
    }

    private static UUID publicId(String raw) {
        try {
            UUID id = UUID.fromString(raw);
            if (id.toString().equalsIgnoreCase(raw)) {
                return id;
            }
        } catch (IllegalArgumentException ignored) {
            // 형식이 잘못된 UUID는 공통 입력 오류로 응답합니다.
        }
        throw new BusinessException(CommonErrorCode.INVALID_INPUT);
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public ErrorResponse databaseReadFailure(RuntimeException failure) {
        log.error("관리자 크리에이터 신청 데이터 처리 실패 ({})", failure.getClass().getSimpleName());
        return ErrorResponse.of(CommonErrorCode.INTERNAL_SERVER_ERROR);
    }

    private static ApplicationList parseStatus(List<String> values) {
        if (values == null) {
            return ApplicationList.PENDING;
        }
        if (values.size() != 1) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        return switch (values.getFirst()) {
            case "PENDING" -> ApplicationList.PENDING;
            case "REVIEWED" -> ApplicationList.REVIEWED;
            default -> throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        };
    }
}
