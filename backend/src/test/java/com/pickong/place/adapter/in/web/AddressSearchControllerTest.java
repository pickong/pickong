package com.pickong.place.adapter.in.web;

import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pickong.common.domain.GeoPoint;
import com.pickong.common.error.BusinessException;
import com.pickong.common.error.GlobalExceptionHandler;
import com.pickong.place.application.dto.AddressCandidate;
import com.pickong.place.application.dto.AddressSearchResult;
import com.pickong.place.application.port.in.AddressSearchUseCase;
import com.pickong.place.domain.PlaceErrorCode;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class AddressSearchControllerTest {

    @Mock
    AddressSearchUseCase addressSearch;

    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new AddressSearchController(addressSearch))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setMessageConverters(new JacksonJsonHttpMessageConverter(JsonMapper.builder().build()))
                .build();
    }

    @Test
    @DisplayName("검색 결과를 { addresses, totalCount }로 돌려줌. 건물 이름이 없으면 null")
    void search() throws Exception {
        given(addressSearch.search("왕십리로 83")).willReturn(new AddressSearchResult(List.of(
                new AddressCandidate("1120011500-112003100001-0-83-21", "서울특별시 성동구 왕십리로 83-21",
                        "서울특별시 성동구 성수동1가 685-696", "아크로 서울포레스트", "04769"),
                new AddressCandidate("1120011500-112003100001-0-83-0", "서울특별시 성동구 왕십리로 83",
                        "서울특별시 성동구 성수동1가 685-700", null, "04770")), 12));

        given(addressSearch.search(null)).willReturn(AddressSearchResult.empty());
        mockMvc.perform(get("/addresses/search"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.addresses.length()").value(0));

        mockMvc.perform(get("/addresses/search").param("q", "왕십리로 83"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCount").value(12))
                .andExpect(jsonPath("$.addresses.length()").value(2))
                .andExpect(jsonPath("$.addresses[0].id").value("1120011500-112003100001-0-83-21"))
                .andExpect(jsonPath("$.addresses[0].roadAddress").value("서울특별시 성동구 왕십리로 83-21"))
                .andExpect(jsonPath("$.addresses[0].jibunAddress").value("서울특별시 성동구 성수동1가 685-696"))
                .andExpect(jsonPath("$.addresses[0].buildingName").value("아크로 서울포레스트"))
                .andExpect(jsonPath("$.addresses[0].zipCode").value("04769"))
                .andExpect(jsonPath("$.addresses[1].buildingName").doesNotExist());
    }

    @Test
    @DisplayName("너무 넓은 검색어는 400, 쓸 수 없으면 503과 오류 코드")
    void searchErrors() throws Exception {
        given(addressSearch.search("서울")).willThrow(new BusinessException(PlaceErrorCode.ADDRESS_QUERY_TOO_BROAD));
        given(addressSearch.search("왕십리로")).willThrow(new BusinessException(PlaceErrorCode.ADDRESS_SEARCH_UNAVAILABLE));

        mockMvc.perform(get("/addresses/search").param("q", "서울"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ADDRESS_QUERY_TOO_BROAD"));
        mockMvc.perform(get("/addresses/search").param("q", "왕십리로"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("ADDRESS_SEARCH_UNAVAILABLE"));
    }

    @Test
    @DisplayName("고른 주소의 위치를 { lat, lng }로 돌려주고, 없으면 404")
    void locate() throws Exception {
        given(addressSearch.locate("1120011500-112003100001-0-83-21")).willReturn(new GeoPoint(37.5612, 127.0371));
        given(addressSearch.locate("bad")).willThrow(new BusinessException(PlaceErrorCode.ADDRESS_LOCATION_NOT_FOUND));

        mockMvc.perform(get("/addresses/1120011500-112003100001-0-83-21/location"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lat").value(37.5612))
                .andExpect(jsonPath("$.lng").value(127.0371));
        mockMvc.perform(get("/addresses/bad/location"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ADDRESS_LOCATION_NOT_FOUND"));
    }
}
