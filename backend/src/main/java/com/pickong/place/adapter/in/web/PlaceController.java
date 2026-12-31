package com.pickong.place.adapter.in.web;

import com.pickong.common.error.BusinessException;
import com.pickong.common.error.CommonErrorCode;
import com.pickong.common.security.LoginUser;
import com.pickong.common.security.CurrentUser;
import com.pickong.place.adapter.in.web.response.PublicPlaceMapResponse;
import com.pickong.place.application.dto.PlaceMapQuery;
import com.pickong.place.application.port.in.PlaceQueryUseCase;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 공개 장소 조회. places만 반환합니다.
 * bbox(서경,남위,동경,북위)는 필수이고, 없으면 400입니다. 한 변이 너무 길어도 400입니다 (MapBoundsPolicy).
 * 가까이 있거나 좌표가 같은 장소를 묶고, cluster=false면 묶지 않은 목록을 돌려줍니다. POST /places는 만들지 않습니다.
 * system=true면 출처가 SYSTEM인 장소만, false면 SYSTEM이 아닌 장소만 읽습니다. 없으면 전체입니다.
 * excludeSaved=true면 로그인한 회원이 저장한 장소를 뺍니다. 저장 핀을 따로 그리는 지도에서 묶음 개수에 또 세지 않게 합니다.
 * zoom은 화면의 지도 줌(512px 타일 기준 정수, 11~21)입니다. 보내면 묶는 칸 크기를 줌으로 정해, 같은 줌에서는 어디로 옮겨도 칸이 같습니다.
 * 이때 범위에 걸친 칸은 범위 밖 부분까지 세므로, 범위 바로 바깥의 장소 · 묶음이 응답에 들어올 수 있습니다.
 */
@RestController
@RequestMapping("/places")
public class PlaceController {

    private final PlaceQueryUseCase places;

    public PlaceController(PlaceQueryUseCase places) {
        this.places = places;
    }

    @GetMapping
    public PublicPlaceMapResponse list(
            @RequestParam String bbox,
            @RequestParam(required = false) String category,
            @RequestParam(defaultValue = "true") boolean cluster,
            @RequestParam(required = false) Boolean system,
            @RequestParam(defaultValue = "false") boolean excludeSaved,
            @RequestParam(required = false) Integer zoom,
            @CurrentUser(required = false) LoginUser viewer) {
        // 전체 장소를 한 번에 돌려주지 않도록 지도 범위를 반드시 받습니다.
        // bbox= 빈 문자열은 Spring이 누락으로 보지 않으므로 여기서 거릅니다.
        if (bbox.isBlank()) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        double[] box = bounds(bbox);
        Long notSavedBy = excludeSaved && viewer != null ? viewer.userId() : null;
        PlaceMapQuery query = new PlaceMapQuery(
                box[0], box[1], box[2], box[3], category, system, notSavedBy, zoom);
        return cluster
                ? PublicPlaceMapResponse.from(places.findMap(query))
                : PublicPlaceMapResponse.ofItems(places.findInBounds(query));
    }

    private static double[] bounds(String bbox) {
        String[] parts = bbox.split(",");
        if (parts.length != 4) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        double[] values = new double[parts.length];
        try {
            for (int i = 0; i < parts.length; i++) {
                values[i] = Double.parseDouble(parts[i].trim());
            }
        } catch (NumberFormatException exception) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        // "NaN" · "Infinity"도 숫자로 읽히므로 따로 거릅니다.
        for (double value : values) {
            if (!Double.isFinite(value)) {
                throw new BusinessException(CommonErrorCode.INVALID_INPUT);
            }
        }
        return values;
    }
}
