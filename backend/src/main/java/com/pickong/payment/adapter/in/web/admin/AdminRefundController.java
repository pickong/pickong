package com.pickong.payment.adapter.in.web.admin;

import com.pickong.common.error.BusinessException;
import com.pickong.common.error.CommonErrorCode;
import com.pickong.common.security.AdminPrincipal;
import com.pickong.common.security.CurrentAdmin;
import com.pickong.payment.application.port.in.AdminRefundUseCase;
import com.pickong.payment.application.port.in.AdminRefundUseCase.Group;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/admin/refunds")
public class AdminRefundController {
    private final AdminRefundUseCase refunds;

    public AdminRefundController(AdminRefundUseCase refunds) {
        this.refunds = refunds;
    }

    @GetMapping
    public List<AdminRefundResponse> list(@CurrentAdmin AdminPrincipal admin,
            @RequestParam(defaultValue = "PENDING") Group status) {
        return refunds.list(admin.adminId(), status).stream().map(AdminRefundResponse::from).toList();
    }

    @PostMapping("/{purchaseId}")
    public ResponseEntity<AdminRefundResponse> review(@CurrentAdmin AdminPrincipal admin, @PathVariable String purchaseId,
            @RequestBody @Valid ReviewRequest request) {
        String reason = request.rejectReason() == null ? "" : request.rejectReason().strip();
        if (!request.approve() && reason.isBlank()) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        var result = refunds.review(admin.adminId(), purchaseId(purchaseId), request.approve(), reason);
        HttpStatus status = result.refund().getStatus().inProgress() ? HttpStatus.ACCEPTED : HttpStatus.OK;
        return ResponseEntity.status(status).body(AdminRefundResponse.from(result));
    }

    public record ReviewRequest(
            @NotNull(message = "승인 여부는 필수입니다.") Boolean approve,
            @Size(max = 300, message = "거절 사유는 300자 이하여야 합니다.") String rejectReason) {
    }

    private static long purchaseId(String raw) {
        try {
            long id = Long.parseLong(raw);
            if (id > 0 && Long.toString(id).equals(raw)) {
                return id;
            }
        } catch (NumberFormatException ignored) {
            // 회원 구매 API와 같은 문자열 식별자 형식입니다.
        }
        throw new BusinessException(CommonErrorCode.INVALID_INPUT);
    }
}
