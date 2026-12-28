package com.pickong.savedplace.adapter.in.web;

import static com.pickong.savedplace.adapter.in.web.SavedPlacePhotoFixtures.member;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pickong.TestcontainersConfiguration;
import com.pickong.savedplace.application.port.out.SavedPlacePersistencePort;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 내 장소 만들기(#312)의 장소 생성과 내 지도 저장이 한 트랜잭션인지 확인합니다.
 * 테스트 트랜잭션 없이 실제로 커밋 · 롤백되어야 해서 따로 두고, 끝나면 만든 행을 직접 지웁니다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, SavedPlacePhotoFixtures.FakeStorageConfig.class})
class MyPlaceAtomicityIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @MockitoSpyBean
    SavedPlacePersistencePort savedPlaces;

    private SavedPlacePhotoFixtures fx;
    private long me;

    @BeforeEach
    void setUp() {
        fx = new SavedPlacePhotoFixtures(jdbc);
        me = fx.user();
    }

    @AfterEach
    void cleanUp() {
        List<Long> places = jdbc.queryForList("SELECT id FROM places WHERE owner_id = ?", Long.class, me);
        fx.cleanUp(List.of(me), places);
    }

    @Test
    @DisplayName("내 지도 저장이 실패하면 장소 생성도 되돌아가 장소 · 저장 장소가 하나도 남지 않는다")
    void rollsBackPlaceWhenSaveFails() throws Exception {
        doThrow(new IllegalStateException("내 지도 저장 실패 흉내")).when(savedPlaces).saveIfAbsent(any());

        // 처리되지 않은 예외는 GlobalExceptionHandler의 안전망이 500으로 응답
        mvc.perform(post("/api/v1/places").servletPath("/api/v1").with(csrf())
                        .with(authentication(member(me))).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"벤치\",\"lat\":37.5,\"lng\":127.0,\"category\":\"PARK\"}"))
                .andExpect(status().isInternalServerError());

        assertThat(fx.count("SELECT count(*) FROM places WHERE owner_id = ?", me)).isZero();
        assertThat(fx.count("SELECT count(*) FROM saved_places WHERE user_id = ?", me)).isZero();
    }

    @Test
    @DisplayName("정상이면 커밋 뒤 장소와 저장 장소가 함께 남는다")
    void commitsBoth() throws Exception {
        mvc.perform(post("/api/v1/places").servletPath("/api/v1").with(csrf()).with(authentication(member(me)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"벤치\",\"lat\":37.5,\"lng\":127.0,\"category\":\"PARK\"}"))
                .andExpect(status().isCreated());

        assertThat(fx.count("SELECT count(*) FROM places WHERE owner_id = ?", me)).isOne();
        assertThat(fx.count("SELECT count(*) FROM saved_places WHERE user_id = ? AND source_type = 'CUSTOM'", me)).isOne();
    }
}
