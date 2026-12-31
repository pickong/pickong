package com.pickong.media.adapter.in.web;

import com.pickong.common.error.BusinessException;
import com.pickong.common.error.CommonErrorCode;
import com.pickong.common.security.AdminPrincipal;
import com.pickong.common.security.CurrentAdmin;
import com.pickong.media.application.dto.AdminMediaId;
import com.pickong.media.application.port.in.AdminMediaUploadUseCase;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/admin/media")
public class AdminMediaController {

    private static final Set<String> PRESIGNED_FIELDS = Set.of("contentType", "sizeBytes");
    private final AdminMediaUploadUseCase uploads;

    public AdminMediaController(AdminMediaUploadUseCase uploads) {
        this.uploads = uploads;
    }

    @PostMapping(value = "/presigned", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public PresignedResponse presigned(@CurrentAdmin AdminPrincipal admin, @RequestBody JsonNode body) {
        if (body == null || !body.isObject() || !PRESIGNED_FIELDS.containsAll(body.propertyNames())) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        JsonNode contentType = body.path("contentType");
        JsonNode size = body.path("sizeBytes");
        if (!contentType.isString() || !size.isIntegralNumber() || !size.canConvertToLong()) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        var ticket = uploads.issue(admin.adminId(), contentType.asString(), size.longValue());
        return new PresignedResponse(ticket.mediaId().toString(), ticket.uploadUrl(), ticket.uploadHeaders());
    }

    @PostMapping("/{mediaId}/confirm")
    public ConfirmResponse confirm(@CurrentAdmin AdminPrincipal admin, @PathVariable String mediaId) {
        var media = uploads.confirm(admin.adminId(), AdminMediaId.parse(mediaId));
        return new ConfirmResponse(media.mediaId().toString(), media.url(), media.contentType(), media.sizeBytes());
    }

    public record PresignedResponse(String mediaId, String uploadUrl, Map<String, String> uploadHeaders) {
        @Override
        public String toString() {
            return "PresignedResponse[mediaId=" + mediaId + "]";
        }
    }

    public record ConfirmResponse(String mediaId, String url, String contentType, long sizeBytes) {
    }
}
