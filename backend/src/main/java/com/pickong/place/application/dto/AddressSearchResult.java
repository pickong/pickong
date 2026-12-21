package com.pickong.place.application.dto;

import java.util.List;

/**
 * 주소 검색 결과 (#629).
 *
 * @param addresses  앞에서부터 최대 {@code AddressSearchUseCase.MAX_RESULTS}건
 * @param totalCount 검색어에 맞는 전체 주소 수. {@code addresses}보다 많으면 화면이 더 자세히 입력하라고 안내합니다
 */
public record AddressSearchResult(List<AddressCandidate> addresses, int totalCount) {

    public AddressSearchResult {
        addresses = List.copyOf(addresses);
    }

    public static AddressSearchResult empty() {
        return new AddressSearchResult(List.of(), 0);
    }
}
