package com.pickong.place.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.pickong.common.domain.BoundingBox;
import com.pickong.common.error.BusinessException;
import com.pickong.common.error.CommonErrorCode;
import com.pickong.common.error.ErrorCode;
import com.pickong.place.application.dto.RepresentativePlaceQuery;
import com.pickong.place.application.port.out.RepresentativePlaceQueryPort;
import com.pickong.place.domain.PlaceErrorCode;
import com.pickong.place.domain.policy.MapCells;
import com.pickong.place.domain.policy.RepresentativeRanking;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class RepresentativePlaceServiceTest {

    private static final BoundingBox SCREEN = new BoundingBox(127.0, 37.4, 127.08, 37.48);

    @Mock
    RepresentativePlaceQueryPort port;

    @InjectMocks
    RepresentativePlaceService service;

    @Test
    @DisplayName("줌으로 정한 칸으로, 빈 카테고리는 전체로 찾는다")
    void cellsByZoom() {
        service.findRepresentatives(new RepresentativePlaceQuery(SCREEN, 13, " ", 7L));

        verify(port).topPerCell(MapCells.covering(127.0, 37.4, 127.08, 37.48, 0x1p-7), null, 7L, RepresentativeRanking.CURRENT);
    }

    @Test
    @DisplayName("범위가 줌의 화면보다 훨씬 넓으면 칸이 너무 많아지지 않게 범위로 칸 크기를 정한다")
    void wideArea() {
        service.findRepresentatives(new RepresentativePlaceQuery(SCREEN, 21, "CAFE", 7L));

        ArgumentCaptor<MapCells> cells = ArgumentCaptor.forClass(MapCells.class);
        verify(port).topPerCell(cells.capture(), eq("CAFE"), eq(7L), eq(RepresentativeRanking.CURRENT));
        assertThat(cells.getValue().maxX() - cells.getValue().minX()).isLessThan(12);
    }

    @Test
    @DisplayName("줌이 범위 밖이거나 화면이 너무 넓으면 읽지 않고 거절한다")
    void rejects() {
        assertRejected(new RepresentativePlaceQuery(SCREEN, 10, null, 7L), CommonErrorCode.INVALID_INPUT);
        assertRejected(new RepresentativePlaceQuery(SCREEN, 22, null, 7L), CommonErrorCode.INVALID_INPUT);
        assertRejected(new RepresentativePlaceQuery(new BoundingBox(127, 37, 128, 38), 12, null, 7L), PlaceErrorCode.BOUNDS_TOO_LARGE);
        verifyNoInteractions(port);
    }

    private void assertRejected(RepresentativePlaceQuery query, ErrorCode code) {
        assertThatThrownBy(() -> service.findRepresentatives(query))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getErrorCode()).isEqualTo(code));
    }
}
