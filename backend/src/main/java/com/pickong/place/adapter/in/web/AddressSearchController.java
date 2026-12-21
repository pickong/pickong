package com.pickong.place.adapter.in.web;

import com.pickong.place.adapter.in.web.response.AddressLocationResponse;
import com.pickong.place.adapter.in.web.response.AddressSearchResponse;
import com.pickong.place.application.port.in.AddressSearchUseCase;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 주소로 위치 찾기 (common 5.31, #629). 내 장소를 지도에서 직접 지정할 때 주소를 검색해 그 위치로 지도를 옮깁니다.
 * 로그인 필수(보안 설정의 기본값).
 */
@RestController
public class AddressSearchController {

    private final AddressSearchUseCase addressSearch;

    public AddressSearchController(AddressSearchUseCase addressSearch) {
        this.addressSearch = addressSearch;
    }

    /**
     * GET /api/v1/addresses/search?q= — 도로명 · 지번 주소, 건물 이름으로 찾기 (최대 10건).
     * q가 없거나 2자 미만이면 빈 결과. 시도 이름만 넣는 등 너무 넓으면 400 {@code ADDRESS_QUERY_TOO_BROAD},
     * 키가 없거나 호출에 실패하면 503 {@code ADDRESS_SEARCH_UNAVAILABLE}.
     */
    @GetMapping("/addresses/search")
    public AddressSearchResponse search(@RequestParam(required = false) String q) {
        return AddressSearchResponse.from(addressSearch.search(q));
    }

    /**
     * GET /api/v1/addresses/{addressId}/location — 검색 결과에서 고른 주소의 위치(건물 기준).
     * 좌표가 없거나 id 형식이 틀리면 404 {@code ADDRESS_LOCATION_NOT_FOUND}, 호출에 실패하면 503 {@code ADDRESS_SEARCH_UNAVAILABLE}.
     */
    @GetMapping("/addresses/{addressId}/location")
    public AddressLocationResponse locate(@PathVariable String addressId) {
        return AddressLocationResponse.from(addressSearch.locate(addressId));
    }
}
