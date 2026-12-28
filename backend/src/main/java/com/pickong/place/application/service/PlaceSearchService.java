package com.pickong.place.application.service;

import com.pickong.place.application.dto.PlaceSearchItem;
import com.pickong.place.application.port.in.PlaceSearchUseCase;
import com.pickong.place.application.port.out.PlaceSearchQueryPort;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class PlaceSearchService implements PlaceSearchUseCase {

    /** 이름이 이보다 짧으면 너무 많은 장소에 걸려서 찾지 않습니다. */
    static final int MIN_KEY_LENGTH = 2;

    static final int MAX_LIMIT = 50;

    /** 한 건물의 장소를 모두 돌려줄 수 있는 크기. 적재한 상가에서 가장 많은 건물이 269곳입니다. */
    static final int MAX_BUILDING_LIMIT = 300;

    private final PlaceSearchQueryPort search;

    public PlaceSearchService(PlaceSearchQueryPort search) {
        this.search = search;
    }

    @Override
    public List<PlaceSearchItem> searchByName(String name, int limit) {
        String key = nameKey(name);
        if (key.codePointCount(0, key.length()) < MIN_KEY_LENGTH || limit < 1) {
            return List.of();
        }
        return search.findByNameKey(key, Math.min(limit, MAX_LIMIT));
    }

    @Override
    public List<PlaceSearchItem> searchByRoadAddress(String roadAddress, int limit) {
        if (roadAddress == null || roadAddress.isBlank() || limit < 1) {
            return List.of();
        }
        return search.findByAddress(roadAddress.strip(), Math.min(limit, MAX_BUILDING_LIMIT));
    }

    /** 공백을 모두 빼고 소문자로. SQL 쪽(PlaceSearchQueryAdapter)도 장소 이름을 같은 방식으로 바꿔 비교합니다. */
    static String nameKey(String name) {
        if (name == null) {
            return "";
        }
        StringBuilder key = new StringBuilder(name.length());
        name.codePoints()
                .filter(c -> !Character.isWhitespace(c) && !Character.isSpaceChar(c))
                .forEach(key::appendCodePoint);
        return key.toString().toLowerCase(Locale.ROOT);
    }
}
