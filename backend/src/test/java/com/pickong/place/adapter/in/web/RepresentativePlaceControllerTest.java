package com.pickong.place.adapter.in.web;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pickong.common.domain.BoundingBox;
import com.pickong.common.error.GlobalExceptionHandler;
import com.pickong.common.security.LoginUser;
import com.pickong.common.web.CurrentUserArgumentResolver;
import com.pickong.place.application.dto.PlaceMapItem;
import com.pickong.place.application.dto.RepresentativeCell;
import com.pickong.place.application.dto.RepresentativePlaceQuery;
import com.pickong.place.application.port.in.RepresentativePlaceUseCase;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class RepresentativePlaceControllerTest {

    private static final UUID PUBLIC_ID = UUID.fromString("6f1e8c2a-1b4d-4e7a-9c3d-0a1b2c3d4e5f");

    @Mock
    RepresentativePlaceUseCase representatives;

    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new RepresentativePlaceController(representatives))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setCustomArgumentResolvers(new CurrentUserArgumentResolver())
                .setMessageConverters(new JacksonJsonHttpMessageConverter(JsonMapper.builder().build()))
                .build();
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(new LoginUser(7L), null, List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("칸마다 후보를 순서대로 돌려준다")
    void cells() throws Exception {
        given(representatives.findRepresentatives(
                new RepresentativePlaceQuery(new BoundingBox(127, 37.4, 127.1, 37.5), 14, null, 7L)))
                .willReturn(List.of());
        given(representatives.findRepresentatives(
                new RepresentativePlaceQuery(new BoundingBox(127, 37.4, 127.1, 37.5), 14, "CAFE", 7L)))
                .willReturn(List.of(new RepresentativeCell(List.of(new RepresentativeCell.Candidate(
                        new PlaceMapItem(PUBLIC_ID, "카페", "서울", 37.45, 127.05, "CAFE", "SYSTEM"), 1)))));

        mockMvc.perform(get("/places/representatives").param("bbox", "127,37.4,127.1,37.5").param("zoom", "14"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cells").isArray());
        mockMvc.perform(get("/places/representatives").param("bbox", "127,37.4,127.1,37.5").param("zoom", "14").param("category", "CAFE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cells[0].places[0].id").value(PUBLIC_ID.toString()))
                .andExpect(jsonPath("$.cells[0].places[0].lat").value(37.45))
                .andExpect(jsonPath("$.cells[0].places[0].lng").value(127.05))
                .andExpect(jsonPath("$.cells[0].places[0].address").value("서울"))
                .andExpect(jsonPath("$.cells[0].places[0].tier").value(1))
                .andExpect(jsonPath("$.cells[0].places[0].sourceType").doesNotExist());
    }

    @Test
    @DisplayName("bbox · zoom이 없거나 형식이 틀리면 400")
    void invalid() throws Exception {
        String bbox = "127,37.4,127.1,37.5";
        String[][] cases = {{null, "14"}, {bbox, null}, {"", "14"}, {bbox, "14.5"}, {"127,37", "14"}, {"a,b,c,d", "14"},
            {"NaN,37.4,127.1,37.5", "14"}, {"127.1,37.4,127,37.5", "14"}};
        for (String[] c : cases) {
            var request = get("/places/representatives");
            if (c[0] != null) {
                request.param("bbox", c[0]);
            }
            if (c[1] != null) {
                request.param("zoom", c[1]);
            }
            mockMvc.perform(request).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                    .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
        }
        verifyNoInteractions(representatives);
    }
}
