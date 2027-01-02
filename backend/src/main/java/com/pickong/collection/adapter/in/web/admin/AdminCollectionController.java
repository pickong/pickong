package com.pickong.collection.adapter.in.web.admin;

import com.pickong.collection.application.dto.AdminCollectionView.Action;
import com.pickong.collection.application.dto.AdminCollectionView.Detail;
import com.pickong.collection.application.dto.AdminCollectionView.Filter;
import com.pickong.collection.application.dto.AdminCollectionView.Page;
import com.pickong.collection.application.port.in.AdminCollectionUseCase;
import com.pickong.common.error.BusinessException;
import com.pickong.common.error.CommonErrorCode;
import com.pickong.common.security.AdminPrincipal;
import com.pickong.common.security.CurrentAdmin;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/admin/collections")
class AdminCollectionController {
    private final AdminCollectionUseCase collections;

    AdminCollectionController(AdminCollectionUseCase collections) {
        this.collections = collections;
    }

    @GetMapping
    Page list(@CurrentAdmin AdminPrincipal admin, @RequestParam(defaultValue = "ALL") Filter filter,
            @RequestParam(required = false) String q, @RequestParam(defaultValue = "0") int page) {
        return collections.list(admin.adminId(), filter, q, page);
    }

    @GetMapping("/{collectionId}")
    Detail detail(@CurrentAdmin AdminPrincipal admin, @PathVariable UUID collectionId) {
        return collections.detail(admin.adminId(), collectionId);
    }

    @PatchMapping("/{collectionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void change(@CurrentAdmin AdminPrincipal admin, @PathVariable UUID collectionId, @RequestBody ChangeRequest request) {
        Action action;
        try {
            action = Action.valueOf(request.action() == null ? "" : request.action());
        } catch (IllegalArgumentException e) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        collections.change(admin.adminId(), collectionId, action, request.reason());
    }

    record ChangeRequest(String action, String reason) {}
}
