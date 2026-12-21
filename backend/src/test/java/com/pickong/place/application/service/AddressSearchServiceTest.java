package com.pickong.place.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;

import com.pickong.common.domain.GeoPoint;
import com.pickong.common.error.BusinessException;
import com.pickong.place.application.dto.AddressCandidate;
import com.pickong.place.application.dto.AddressSearchResult;
import com.pickong.place.application.port.out.AddressDirectoryPort;
import com.pickong.place.domain.PlaceErrorCode;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AddressSearchServiceTest {

    @Mock
    AddressDirectoryPort directory;

    @InjectMocks
    AddressSearchService service;

    @Test
    @DisplayName("앞뒤 공백 · API가 받지 않는 특수문자를 빼고 최대 10건을 찾음")
    void search() {
        AddressSearchResult found = new AddressSearchResult(
                List.of(new AddressCandidate("id", "서울특별시 성동구 왕십리로 83-21", "성수동1가 685-696", null, "04769")), 1);
        given(directory.search("왕십리로 83-21", 10)).willReturn(found);

        assertThat(service.search("  [왕십리로]   83-21 % ")).isEqualTo(found);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   ", "가", "%=<>"})
    @DisplayName("정리한 검색어가 2자 미만이면 부르지 않고 빈 결과")
    void tooShort(String query) {
        assertThat(service.search(query)).isEqualTo(AddressSearchResult.empty());
        verifyNoInteractions(directory);
    }

    @Test
    @DisplayName("고른 주소의 좌표를 돌려주고, 없으면 404 ADDRESS_LOCATION_NOT_FOUND")
    void locate() {
        given(directory.locate("a-b")).willReturn(Optional.of(new GeoPoint(37.5, 127.0)));
        given(directory.locate("none")).willReturn(Optional.empty());

        assertThat(service.locate(" a-b ")).isEqualTo(new GeoPoint(37.5, 127.0));
        assertThatThrownBy(() -> service.locate("none")).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(PlaceErrorCode.ADDRESS_LOCATION_NOT_FOUND));
        assertThatThrownBy(() -> service.locate(" ")).isInstanceOf(BusinessException.class);
    }
}
