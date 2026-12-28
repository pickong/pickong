package com.pickong.place.application.port.in;

import com.pickong.place.application.dto.RepresentativeCell;
import com.pickong.place.application.dto.RepresentativePlaceQuery;
import java.util.List;

/** 지도를 축소했을 때 숫자 묶음 대신 보여 줄 SYSTEM 대표 장소 조회. */
public interface RepresentativePlaceUseCase {

    /** 화면에 걸친 격자 칸마다 대표 후보를 고릅니다. 장소가 없는 칸은 빠집니다. */
    List<RepresentativeCell> findRepresentatives(RepresentativePlaceQuery query);
}
