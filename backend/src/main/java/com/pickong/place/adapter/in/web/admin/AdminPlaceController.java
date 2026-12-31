package com.pickong.place.adapter.in.web.admin;

import com.pickong.common.error.BusinessException;
import com.pickong.common.error.CommonErrorCode;
import com.pickong.common.security.AdminPrincipal;
import com.pickong.common.security.CurrentAdmin;
import com.pickong.place.application.port.in.AdminPlaceCommandUseCase;
import com.pickong.place.application.port.in.AdminPlaceQueryUseCase;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/admin/places")
public class AdminPlaceController {

    private final AdminPlaceQueryUseCase places;
    private final AdminPlaceCommandUseCase commands;

    public AdminPlaceController(AdminPlaceQueryUseCase places, AdminPlaceCommandUseCase commands) {
        this.places = places;
        this.commands = commands;
    }

    @GetMapping
    public List<AdminPlaceResponse> list(@CurrentAdmin AdminPrincipal admin) {
        return places.list().stream().map(AdminPlaceResponse::from).toList();
    }

    @GetMapping("/{placeId}")
    public AdminPlaceResponse.Detail detail(@CurrentAdmin AdminPrincipal admin, @PathVariable String placeId) {
        return AdminPlaceResponse.Detail.from(places.get(parsePlaceId(placeId)));
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public AdminPlaceResponse.Detail create(@CurrentAdmin AdminPrincipal admin, @RequestBody JsonNode body) {
        var request = AdminPlaceCreateRequest.from(body);
        return AdminPlaceResponse.Detail.from(commands.create(admin.adminId(), request.toCommand()));
    }

    @PatchMapping(value = "/{placeId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AdminPlaceResponse.Detail update(@CurrentAdmin AdminPrincipal admin, @PathVariable String placeId,
            @RequestBody JsonNode body) {
        UUID id = parsePlaceId(placeId);
        return AdminPlaceResponse.Detail.from(commands.update(admin.adminId(), id, AdminPlaceUpdateRequest.toCommand(body)));
    }

    @DeleteMapping("/{placeId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@CurrentAdmin AdminPrincipal admin, @PathVariable String placeId) {
        commands.delete(admin.adminId(), parsePlaceId(placeId));
    }

    private static UUID parsePlaceId(String raw) {
        try {
            UUID id = UUID.fromString(raw);
            if (id.toString().equalsIgnoreCase(raw)) {
                return id;
            }
        } catch (IllegalArgumentException ignored) {
            // Use the same error for malformed and abbreviated UUIDs.
        }
        throw new BusinessException(CommonErrorCode.INVALID_INPUT);
    }
}
