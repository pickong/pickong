package com.pickong.inquiry.adapter.in.web;

import com.pickong.common.security.AdminPrincipal;
import com.pickong.common.security.CurrentAdmin;
import com.pickong.inquiry.application.port.in.VocImprovementUseCase;
import com.pickong.inquiry.application.dto.VocImprovementView;
import com.pickong.inquiry.domain.vo.VocImprovementStatus;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class VocImprovementController {
    private final VocImprovementUseCase tasks;
    public VocImprovementController(VocImprovementUseCase tasks) { this.tasks = tasks; }
    public record CreateRequest(String title) {}
    public record UpdateRequest(VocImprovementStatus status) {}
    public record LinkRequest(UUID improvementId) {}
    @GetMapping("/admin/voc/improvements")
    public List<VocImprovementView> list() { return tasks.list(); }
    @PostMapping("/admin/voc/improvements")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, UUID> create(@CurrentAdmin AdminPrincipal admin, @RequestBody CreateRequest request) {
        return Map.of("id", tasks.create(admin.adminId(), request.title()));
    }
    @PatchMapping("/admin/voc/improvements/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void update(@CurrentAdmin AdminPrincipal admin, @PathVariable UUID id, @RequestBody UpdateRequest request) {
        tasks.update(admin.adminId(), id, request.status());
    }
    @PutMapping("/admin/inquiries/{inquiryId}/improvement")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void link(@CurrentAdmin AdminPrincipal admin, @PathVariable UUID inquiryId, @RequestBody LinkRequest request) {
        tasks.link(admin.adminId(), inquiryId, request.improvementId());
    }
}
