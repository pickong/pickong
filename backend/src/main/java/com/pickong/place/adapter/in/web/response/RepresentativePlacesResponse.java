package com.pickong.place.adapter.in.web.response;

import com.pickong.place.application.dto.PlaceMapItem;
import com.pickong.place.application.dto.RepresentativeCell;
import java.util.List;

/**
 * 지도 대표 장소 응답. cells는 장소가 있는 칸이고, places는 그 칸의 후보를 먼저 보여 줄 순서대로 담습니다.
 * 모두 SYSTEM 장소라 sourceType은 보내지 않습니다.
 */
public record RepresentativePlacesResponse(List<Cell> cells) {

    public record Cell(List<Candidate> places) {
    }

    /** @param tier 중요도 등급. 작을수록 먼저 */
    public record Candidate(
            String id, String name, String address, double lat, double lng, String category, int tier) {
    }

    public static RepresentativePlacesResponse from(List<RepresentativeCell> cells) {
        return new RepresentativePlacesResponse(cells.stream()
                .map(cell -> new Cell(cell.candidates().stream().map(RepresentativePlacesResponse::from).toList()))
                .toList());
    }

    private static Candidate from(RepresentativeCell.Candidate candidate) {
        PlaceMapItem place = candidate.place();
        return new Candidate(place.publicId().toString(), place.name(), place.address(),
                place.latitude(), place.longitude(), place.category(), candidate.tier());
    }
}
