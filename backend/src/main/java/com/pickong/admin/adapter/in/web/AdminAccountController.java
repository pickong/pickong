package com.pickong.admin.adapter.in.web;

import com.pickong.admin.application.dto.AdminAuditLogPage;
import com.pickong.admin.application.dto.ManagedAdminAccount;
import com.pickong.admin.application.port.in.AdminAccountManagementUseCase;
import com.pickong.admin.domain.vo.AdminRole;
import com.pickong.admin.domain.vo.AdminStatus;
import com.pickong.common.error.BusinessException;
import com.pickong.common.error.CommonErrorCode;
import com.pickong.common.security.AdminPrincipal;
import com.pickong.common.security.CurrentAdmin;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 관리자 · 스태프 계정 관리 (#502). 경로는 관리자 이상만 열리고(SecurityConfig), 누구를 관리할 수 있는지는 서비스가 정합니다.
 * 쓰기 요청은 관리자 CSRF가 필요합니다.
 */
@RestController
@RequestMapping("/admin/accounts")
public class AdminAccountController {
    private final AdminAccountManagementUseCase accounts;

    public AdminAccountController(AdminAccountManagementUseCase accounts) {
        this.accounts = accounts;
    }

    @GetMapping
    public List<AccountResponse> list(@CurrentAdmin AdminPrincipal admin) {
        return accounts.list(admin.adminId()).stream().map(AccountResponse::from).toList();
    }

    @GetMapping("/{id}")
    public AccountResponse detail(@CurrentAdmin AdminPrincipal admin, @PathVariable String id) {
        return AccountResponse.from(accounts.detail(admin.adminId(), identifier(id)));
    }

    /** 그 관리자가 한 작업 기록. 응답 형식은 감사 기록(GET /admin/audit-logs)과 같습니다 */
    @GetMapping("/{id}/actions")
    public AdminAuditLogPage actions(@CurrentAdmin AdminPrincipal admin, @PathVariable String id,
            @RequestParam(defaultValue = "0") int page) {
        return accounts.actions(admin.adminId(), identifier(id), page);
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public AccountResponse create(@CurrentAdmin AdminPrincipal admin, @RequestBody CreateRequest request) {
        return AccountResponse.from(accounts.create(admin.adminId(), request.username(), request.password(), request.role()));
    }

    @PostMapping(value = "/{id}/suspend", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AccountResponse suspend(@CurrentAdmin AdminPrincipal admin, @PathVariable String id,
            @RequestBody ReasonRequest request) {
        return AccountResponse.from(accounts.suspend(admin.adminId(), identifier(id), request.reason()));
    }

    @PostMapping("/{id}/restore")
    public AccountResponse restore(@CurrentAdmin AdminPrincipal admin, @PathVariable String id) {
        return AccountResponse.from(accounts.restore(admin.adminId(), identifier(id)));
    }

    /** 삭제는 되돌릴 수 없습니다. 행은 남고 상태만 DELETED가 됩니다 */
    @DeleteMapping(value = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AccountResponse delete(@CurrentAdmin AdminPrincipal admin, @PathVariable String id,
            @RequestBody ReasonRequest request) {
        return AccountResponse.from(accounts.delete(admin.adminId(), identifier(id), request.reason()));
    }

    @PatchMapping(value = "/{id}/role", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AccountResponse changeRole(@CurrentAdmin AdminPrincipal admin, @PathVariable String id,
            @RequestBody RoleRequest request) {
        return AccountResponse.from(accounts.changeRole(admin.adminId(), identifier(id), request.role()));
    }

    @PutMapping(value = "/{id}/password", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resetPassword(@CurrentAdmin AdminPrincipal admin, @PathVariable String id,
            @RequestBody PasswordRequest request) {
        accounts.resetPassword(admin.adminId(), identifier(id), request.password());
    }

    private static long identifier(String raw) {
        try {
            long id = Long.parseLong(raw);
            if (id <= 0) throw new NumberFormatException();
            return id;
        } catch (NumberFormatException exception) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
    }

    public record CreateRequest(String username, String password, String role) {
        @Override
        public String toString() {
            return "Admin account create request for " + username;
        }
    }

    public record ReasonRequest(String reason) { }

    public record RoleRequest(String role) { }

    public record PasswordRequest(String password) {
        @Override
        public String toString() {
            return "Admin password reset request";
        }
    }

    /**
     * @param createdBy      만든 관리자 아이디 (SQL로 넣은 계정이면 null)
     * @param manageable     정지 · 해제 · 삭제 · 비밀번호 초기화 가능 여부
     * @param roleChangeable 관리자 ↔ 스태프 역할 변경 가능 여부
     * @param self           요청한 관리자 본인
     */
    public record AccountResponse(String id, String username, AdminRole role, AdminStatus status, String statusReason,
            OffsetDateTime statusChangedAt, String createdBy, OffsetDateTime lastLoginAt, OffsetDateTime createdAt,
            long actionCount, OffsetDateTime lastActionAt, boolean manageable, boolean roleChangeable, boolean self) {

        static AccountResponse from(ManagedAdminAccount managed) {
            var view = managed.account();
            return new AccountResponse(String.valueOf(view.id()), view.username(), view.role(), view.status(),
                    view.statusReason(), view.statusChangedAt(), view.createdByUsername(), view.lastLoginAt(),
                    view.createdAt(), view.actionCount(), view.lastActionAt(), managed.manageable(),
                    managed.roleChangeable(), managed.self());
        }
    }
}
