package com.pickong.place.adapter.in.web.response;

import com.pickong.place.application.dto.AddressCandidate;
import com.pickong.place.application.dto.AddressSearchResult;
import java.util.List;

/**
 * 주소 검색 결과 ({@code GET /addresses/search}, common 5.31, #629).
 *
 * @param totalCount 검색어에 맞는 전체 주소 수. {@code addresses}보다 많으면 화면이 더 자세히 입력하라고 안내합니다
 */
public record AddressSearchResponse(List<Address> addresses, int totalCount) {

    /** @param buildingName 건물 이름. 없으면 null */
    public record Address(String id, String roadAddress, String jibunAddress, String buildingName, String zipCode) {

        static Address from(AddressCandidate candidate) {
            return new Address(candidate.id(), candidate.roadAddress(), candidate.jibunAddress(),
                    candidate.buildingName(), candidate.zipCode());
        }
    }

    public static AddressSearchResponse from(AddressSearchResult result) {
        return new AddressSearchResponse(result.addresses().stream().map(Address::from).toList(), result.totalCount());
    }
}
