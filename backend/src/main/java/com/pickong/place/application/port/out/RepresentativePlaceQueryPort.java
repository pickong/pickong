package com.pickong.place.application.port.out;

import com.pickong.place.application.dto.RepresentativeCell;
import com.pickong.place.domain.policy.MapCells;
import com.pickong.place.domain.policy.RepresentativeRanking;
import java.util.List;

public interface RepresentativePlaceQueryPort {

    /**
     * 칸마다 공개 SYSTEM 장소를 순서대로 최대 {@code ranking.candidatesPerCell()}곳. 칸 전체에서 고르므로 화면 위치와 관계없이 같은 결과입니다.
     *
     * @param category null이면 전체
     * @param viewerId 이 회원이 저장한 장소는 뺍니다
     */
    List<RepresentativeCell> topPerCell(MapCells cells, String category, long viewerId, RepresentativeRanking ranking);
}
