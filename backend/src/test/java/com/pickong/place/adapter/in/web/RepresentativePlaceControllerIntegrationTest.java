package com.pickong.place.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pickong.TestcontainersConfiguration;
import com.pickong.common.security.LoginUser;
import java.util.List;
import java.util.UUID;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code GET /places/representatives} (common 5.32). 실제 보안 설정에서 비로그인 요청을 막는지,
 * 고정 경로가 장소 상세({@code GET /places/{placeId}}, savedplace)로 가지 않는지,
 * 공개 범위와 보는 회원의 저장 여부가 HTTP까지 이어지는지 확인합니다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class RepresentativePlaceControllerIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    @DisplayName("로그인하지 않으면 401이고 장소를 돌려주지 않는다 (상세 경로의 400이 아님)")
    void requiresLogin() throws Exception {
        place("공개", "SYSTEM", "PUBLIC", null);

        MvcResult result = mvc.perform(representatives())
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.cells").doesNotExist())
                .andReturn();

        // @CurrentUser도 401로 막으므로, 보안 필터에서 먼저 막혀 컨트롤러가 정해지지 않은 것까지 봅니다
        assertThat(result.getHandler()).isNull();
    }

    @Test
    @DisplayName("로그인하면 공개 · 활성 SYSTEM 장소만 받고, 내가 저장한 장소만 빠진다")
    void visibilityAndSaved() throws Exception {
        long me = user();
        long other = user();
        place("공개", "SYSTEM", "PUBLIC", null);
        place("비공개", "SYSTEM", "PRIVATE", null);
        place("내 장소", "CUSTOM", "PRIVATE", me);
        long deleted = place("삭제", "SYSTEM", "PUBLIC", null);
        jdbc.update("UPDATE places SET deleted_at = now() WHERE id = ?", deleted);
        save(me, place("내가 저장", "SYSTEM", "PUBLIC", null));
        save(other, place("남이 저장", "SYSTEM", "PUBLIC", null));

        mvc.perform(representatives().with(authentication(member(me))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cells[*].places[*].name", Matchers.containsInAnyOrder("공개", "남이 저장")));
        mvc.perform(representatives().with(authentication(member(other))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cells[*].places[*].name", Matchers.containsInAnyOrder("공개", "내가 저장")));
    }

    /** 다른 데이터가 없는 바다 위 범위 */
    private static MockHttpServletRequestBuilder representatives() {
        return get("/api/v1/places/representatives").servletPath("/api/v1")
                .param("bbox", "131.0000,10.0000,131.0100,10.0100").param("zoom", "15");
    }

    private long user() {
        String username = "r" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        long id = jdbc.queryForObject("INSERT INTO users (username, email) VALUES (?, ?) RETURNING id",
                Long.class, username, username + "@example.com");
        jdbc.update("""
                INSERT INTO user_terms_agreements (user_id, terms_id, agreed_at)
                SELECT ?, id, now() FROM terms WHERE is_required = TRUE
                """, id);
        return id;
    }

    private long place(String name, String sourceType, String visibility, Long ownerId) {
        return jdbc.queryForObject("""
                INSERT INTO places (source_type, name, location, category, visibility, owner_id)
                VALUES (?, ?, ST_SetSRID(ST_MakePoint(131.005, 10.005), 4326)::geography, 'CAFE', ?, ?)
                RETURNING id
                """, Long.class, sourceType, name, visibility, ownerId);
    }

    private void save(long userId, long placeId) {
        jdbc.update("INSERT INTO saved_places (user_id, place_id, source_type) VALUES (?, ?, 'SEARCH')", userId, placeId);
    }

    private static UsernamePasswordAuthenticationToken member(long userId) {
        return UsernamePasswordAuthenticationToken.authenticated(
                new LoginUser(userId), null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
    }
}
