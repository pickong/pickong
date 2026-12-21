package com.pickong.place.application.port.in;

import com.pickong.common.domain.GeoPoint;
import com.pickong.place.application.dto.AddressSearchResult;

/**
 * 주소로 위치 찾기 (#629). 내 장소를 지도에서 직접 지정할 때, 주소를 검색해 그 위치로 지도를 옮기는 데 씁니다.
 * 좌표는 건물 기준이라 화면은 이 위치로 지도를 옮기기만 하고, 사용자가 핀을 맞춘 뒤 확정합니다.
 */
public interface AddressSearchUseCase {

    /** 한 번에 돌려주는 최대 주소 수 */
    int MAX_RESULTS = 10;

    /**
     * 도로명 · 지번 주소나 건물 이름으로 주소를 찾습니다. 가게 이름은 찾지 않습니다.
     *
     * @param query 검색어. 앞뒤 공백 · 쓸 수 없는 특수문자를 빼고 2자 미만이면 부르지 않고 빈 결과
     * @throws com.pickong.common.error.BusinessException {@code ADDRESS_QUERY_TOO_BROAD} · {@code ADDRESS_SEARCH_UNAVAILABLE}
     */
    AddressSearchResult search(String query);

    /**
     * 검색 결과에서 고른 주소의 위치(건물 기준)를 돌려줍니다.
     *
     * @param addressId {@link com.pickong.place.application.dto.AddressCandidate#id()}
     * @throws com.pickong.common.error.BusinessException {@code ADDRESS_LOCATION_NOT_FOUND} · {@code ADDRESS_SEARCH_UNAVAILABLE}
     */
    GeoPoint locate(String addressId);
}
