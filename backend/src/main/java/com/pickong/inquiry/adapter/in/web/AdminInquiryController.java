package com.pickong.inquiry.adapter.in.web;

import com.pickong.common.error.BusinessException;
import com.pickong.common.error.CommonErrorCode;
import com.pickong.common.security.AdminPrincipal;
import com.pickong.common.security.CurrentAdmin;
import com.pickong.inquiry.application.dto.AdminInquiryView;
import com.pickong.inquiry.application.port.in.AdminInquiryUseCase;
import com.pickong.inquiry.adapter.in.web.request.ClassifyInquiryRequest;
import com.pickong.inquiry.domain.vo.InquiryStatus;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AdminInquiryController {

    private final AdminInquiryUseCase inquiries;

    public AdminInquiryController(AdminInquiryUseCase inquiries) {
        this.inquiries = inquiries;
    }

    /** status는 ALL, PENDING, RESOLVED, CANCELLED 중 하나. 그 외 값은 400 */
    @GetMapping("/admin/inquiries")
    public List<AdminInquiryView> list(@RequestParam(defaultValue = "ALL") String status) {
        return inquiries.list(parse(status));
    }

    @PostMapping("/admin/inquiries/{inquiryId}/resolve")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resolve(@CurrentAdmin AdminPrincipal admin, @PathVariable UUID inquiryId) {
        inquiries.resolve(admin.adminId(), inquiryId);
    }

    @PatchMapping("/admin/inquiries/{inquiryId}/analysis")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void classify(@CurrentAdmin AdminPrincipal admin, @PathVariable UUID inquiryId,
            @RequestBody ClassifyInquiryRequest request) {
        inquiries.classify(admin.adminId(), inquiryId, request.issueKind(), request.rootCause());
    }

    private static InquiryStatus parse(String status) {
        if ("ALL".equals(status)) {
            return null;
        }
        try {
            return InquiryStatus.valueOf(status);
        } catch (IllegalArgumentException e) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
    }
}
