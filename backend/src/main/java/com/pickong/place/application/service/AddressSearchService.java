package com.pickong.place.application.service;

import com.pickong.common.domain.GeoPoint;
import com.pickong.common.error.BusinessException;
import com.pickong.place.application.dto.AddressSearchResult;
import com.pickong.place.application.port.in.AddressSearchUseCase;
import com.pickong.place.application.port.out.AddressDirectoryPort;
import com.pickong.place.domain.PlaceErrorCode;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

@Service
public class AddressSearchService implements AddressSearchUseCase {

    /** 행정안전부 API가 받지 않는 특수문자(E0013). 빼고 보내면 나머지 글자로 찾습니다. */
    private static final Pattern FORBIDDEN = Pattern.compile("[%=<>\\[\\]]");

    /** 행정안전부 API는 2자 미만 검색어를 거절합니다(E0008). */
    static final int MIN_LENGTH = 2;

    private final AddressDirectoryPort directory;

    public AddressSearchService(AddressDirectoryPort directory) {
        this.directory = directory;
    }

    @Override
    public AddressSearchResult search(String query) {
        String keyword = keyword(query);
        if (keyword.length() < MIN_LENGTH) {
            return AddressSearchResult.empty();
        }
        return directory.search(keyword, MAX_RESULTS);
    }

    @Override
    public GeoPoint locate(String addressId) {
        if (addressId == null || addressId.isBlank()) {
            throw new BusinessException(PlaceErrorCode.ADDRESS_LOCATION_NOT_FOUND);
        }
        return directory.locate(addressId.strip())
                .orElseThrow(() -> new BusinessException(PlaceErrorCode.ADDRESS_LOCATION_NOT_FOUND));
    }

    static String keyword(String query) {
        if (query == null) {
            return "";
        }
        return FORBIDDEN.matcher(query).replaceAll(" ").strip().replaceAll("\\s+", " ");
    }
}
