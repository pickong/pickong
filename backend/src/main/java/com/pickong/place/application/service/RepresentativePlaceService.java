package com.pickong.place.application.service;

import com.pickong.common.domain.BoundingBox;
import com.pickong.common.error.BusinessException;
import com.pickong.common.error.CommonErrorCode;
import com.pickong.place.application.dto.RepresentativeCell;
import com.pickong.place.application.dto.RepresentativePlaceQuery;
import com.pickong.place.application.port.in.RepresentativePlaceUseCase;
import com.pickong.place.application.port.out.RepresentativePlaceQueryPort;
import com.pickong.place.domain.PlaceErrorCode;
import com.pickong.place.domain.policy.MapCells;
import com.pickong.place.domain.policy.MapGridPolicy;
import com.pickong.place.domain.policy.RepresentativeRanking;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class RepresentativePlaceService implements RepresentativePlaceUseCase {

    private final RepresentativePlaceQueryPort representatives;

    public RepresentativePlaceService(RepresentativePlaceQueryPort representatives) {
        this.representatives = representatives;
    }

    @Override
    public List<RepresentativeCell> findRepresentatives(RepresentativePlaceQuery query) {
        BoundingBox area = query.area();
        int zoom = query.zoom();
        if (zoom < MapGridPolicy.MIN_ZOOM || zoom > MapGridPolicy.MAX_ZOOM) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        if (area.isTooLarge()) {
            throw new BusinessException(PlaceErrorCode.BOUNDS_TOO_LARGE);
        }
        // 숫자 묶음과 같은 칸을 씁니다. 범위가 그 줌의 화면보다 훨씬 넓으면 칸이 너무 많아지므로 범위로 크기를 정합니다.
        double cellSize = MapGridPolicy.fitsZoom(area.west(), area.south(), area.east(), area.north(), zoom)
                ? MapGridPolicy.cellSizeAtZoom(zoom)
                : MapGridPolicy.cellSize(area.west(), area.south(), area.east(), area.north());
        MapCells cells = MapCells.covering(area.west(), area.south(), area.east(), area.north(), cellSize);
        return representatives.topPerCell(cells, query.category(), query.viewerId(), RepresentativeRanking.CURRENT);
    }
}
