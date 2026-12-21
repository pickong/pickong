package com.pickong.place.application.port.out;

import com.pickong.common.domain.GeoPoint;
import com.pickong.place.application.dto.AddressSearchResult;
import java.util.Optional;

/**
 * 주소 검색 · 좌표 제공자 (#629). 지금은 행정안전부 도로명주소 API이고, 결과 좌표를 저장할 수 있는 제공자만 씁니다(#333과 같은 이유).
 * 키가 없거나 호출에 실패하면 {@code ADDRESS_SEARCH_UNAVAILABLE}, 검색어가 너무 넓으면 {@code ADDRESS_QUERY_TOO_BROAD}를 던집니다.
 */
public interface AddressDirectoryPort {

    /** @param keyword 정리된 검색어 (2자 이상) */
    AddressSearchResult search(String keyword, int size);

    /** 주소 id의 좌표. id 형식이 틀리거나 좌표가 하나로 정해지지 않으면 빈 값 */
    Optional<GeoPoint> locate(String addressId);
}
