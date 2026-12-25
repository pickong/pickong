package com.pickong.place.application.dto;

import java.util.List;

/** 지도 격자 한 칸의 대표 장소 후보. 먼저 보여 줄 순서대로이고, 한 곳 이상입니다. */
public record RepresentativeCell(List<Candidate> candidates) {

    public RepresentativeCell {
        candidates = List.copyOf(candidates);
    }

    /** @param tier 서비스가 정한 중요도 등급. 작을수록 먼저 (RepresentativeRanking) */
    public record Candidate(PlaceMapItem place, int tier) {
    }
}
