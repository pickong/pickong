package com.pickong.analytics.adapter.in.web;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pickong.TestcontainersConfiguration;
import com.pickong.common.security.AdminPrincipal;
import com.pickong.common.security.LoginUser;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/** 콘텐츠 성과의 days, limit, applied. 회원 인증은 기존 관리자 조회와 같다. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class ContentPerformanceApiIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    private long adminId;

    @BeforeEach
    void setUp() {
        adminId = jdbc.queryForObject("""
                INSERT INTO admins (username, password_hash, role, status)
                VALUES (?, 'test-only', 'OPERATOR', 'ACTIVE') RETURNING id
                """, Long.class, "perf-" + UUID.randomUUID().toString().substring(0, 8));
    }

    @Test
    void defaultsAndEchoesAppliedWindow() throws Exception {
        mvc.perform(admin(get("/api/v1/admin/stats/contents").servletPath("/api/v1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.applied.days").value(0))
                .andExpect(jsonPath("$.applied.limit").value(10))
                .andExpect(jsonPath("$.feeds").isArray());
        mvc.perform(admin(get("/api/v1/admin/stats/contents").servletPath("/api/v1").param("days", "30").param("limit", "100")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.applied.days").value(30))
                .andExpect(jsonPath("$.applied.limit").value(100));
    }

    @Test
    void rejectsValuesOutsideTheScreenContract() throws Exception {
        mvc.perform(admin(get("/api/v1/admin/stats/contents").servletPath("/api/v1").param("days", "1")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_INPUT"));
        mvc.perform(admin(get("/api/v1/admin/stats/contents").servletPath("/api/v1").param("limit", "11")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_INPUT"));
        mvc.perform(admin(get("/api/v1/admin/stats/contents").servletPath("/api/v1").param("days", "abc")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
    }

    @Test
    void anonymousAndMemberCannotRead() throws Exception {
        mvc.perform(get("/api/v1/admin/stats/contents").servletPath("/api/v1"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mvc.perform(get("/api/v1/admin/stats/contents").servletPath("/api/v1")
                        .with(authentication(UsernamePasswordAuthenticationToken.authenticated(
                                new LoginUser(1L), null, List.of(new SimpleGrantedAuthority("ROLE_USER"))))))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    private MockHttpServletRequestBuilder admin(MockHttpServletRequestBuilder request) {
        return request.with(authentication(UsernamePasswordAuthenticationToken.authenticated(new AdminPrincipal(adminId), null,
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN")))));
    }
}
