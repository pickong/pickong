package com.pickong.place.application.port.out;

import com.pickong.place.application.dto.PlaceSearchItem;
import java.util.List;

/** 이름 · 도로명주소로 공개 장소 찾기. */
public interface PlaceSearchQueryPort {

    /**
     * 공백을 뺀 소문자 이름(key)이 장소 이름에 들어 있거나, 장소 이름이 key에 들어 있는 공개 장소.
     *
     * @param key 공백을 빼고 소문자로 바꾼 이름
     */
    List<PlaceSearchItem> findByNameKey(String key, int limit);

    /** 주소가 같은 공개 장소. 먼저 등록된 순 */
    List<PlaceSearchItem> findByAddress(String address, int limit);
}
