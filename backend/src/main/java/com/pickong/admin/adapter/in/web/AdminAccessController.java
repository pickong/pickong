package com.pickong.admin.adapter.in.web;

import com.pickong.admin.application.dto.AdminAccessLogFilter;
import com.pickong.admin.application.dto.AdminAccessLogPage;
import com.pickong.admin.application.dto.AdminIpBlockView;
import com.pickong.admin.application.port.in.AdminAccessLogQueryUseCase;
import com.pickong.admin.application.port.in.AdminIpBlockUseCase;
import com.pickong.common.error.BusinessException;
import com.pickong.common.error.CommonErrorCode;
import com.pickong.common.security.AdminPrincipal;
import com.pickong.common.security.CurrentAdmin;
import com.pickong.common.web.ClientIp;
import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 관리자 접속 기록(IP)과 관리자 화면 IP 차단 (#502). 최고 관리자 · 관리자만 (SecurityConfig) */
@RestController
public class AdminAccessController {
    private final AdminAccessLogQueryUseCase accessLogs;
    private final AdminIpBlockUseCase ipBlocks;

    public AdminAccessController(AdminAccessLogQueryUseCase accessLogs, AdminIpBlockUseCase ipBlocks) {
        this.accessLogs = accessLogs;
        this.ipBlocks = ipBlocks;
    }

    /** event: LOGIN_SUCCESS · LOGIN_FAILURE · LOGOUT. adminId는 관리자 계정 상세에서 씁니다 */
    @GetMapping("/admin/access-logs")
    public AdminAccessLogPage accessLogs(@CurrentAdmin AdminPrincipal admin,
            @RequestParam(required = false) String event,
            @RequestParam(required = false) String ip,
            @RequestParam(required = false) String username,
            @RequestParam(required = false) String adminId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "0") int page) {
        Long id = blankToNull(adminId) == null ? null : identifier(adminId);
        return accessLogs.list(admin.adminId(), new AdminAccessLogFilter(blankToNull(event), blankToNull(ip),
                blankToNull(username), id, from, to, page));
    }

    /** status: ACTIVE(지금 차단 중, 기본) · ENDED(풀렸거나 기간이 지남) */
    @GetMapping("/admin/ip-blocks")
    public List<AdminIpBlockView> ipBlocks(@CurrentAdmin AdminPrincipal admin,
            @RequestParam(defaultValue = "ACTIVE") String status, @RequestParam(defaultValue = "0") int page) {
        if (!status.equals("ACTIVE") && !status.equals("ENDED")) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        return ipBlocks.list(admin.adminId(), status.equals("ACTIVE"), page);
    }

    @PostMapping(value = "/admin/ip-blocks", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public AdminIpBlockView block(@CurrentAdmin AdminPrincipal admin, @RequestBody BlockRequest body, HttpServletRequest request) {
        return ipBlocks.block(admin.adminId(), ClientIp.of(request), body.ip(), body.duration(), body.reason());
    }

    /** 본문은 선택 ({reason}) */
    @DeleteMapping("/admin/ip-blocks/{id}")
    public AdminIpBlockView release(@CurrentAdmin AdminPrincipal admin, @PathVariable String id,
            @RequestBody(required = false) ReleaseRequest body) {
        return ipBlocks.release(admin.adminId(), identifier(id), body == null ? null : body.reason());
    }

    public record BlockRequest(String ip, String duration, String reason) { }

    public record ReleaseRequest(String reason) { }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static long identifier(String raw) {
        try {
            long id = Long.parseLong(raw.strip());
            if (id <= 0) throw new NumberFormatException();
            return id;
        } catch (NumberFormatException exception) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
    }
}
