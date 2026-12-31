package com.pickong.inquiry.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pickong.TestcontainersConfiguration;
import com.pickong.common.security.AdminPrincipal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/** 관리자 문의 분류 API의 HTTP 입력 검증 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class AdminInquiryHttpIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void unknownValueOrBrokenJsonIsInvalidInputAndSavesNothing() throws Exception {
        long admin = admin();
        UUID inquiryId = inquiry(user());

        // 목록에 없는 문제 종류, 목록에 없는 원인, 깨진 JSON 모두 400 INVALID_INPUT이어야됨
        for (String body : List.of(
                "{\"issueKind\":\"BUGS\",\"rootCause\":\"PRODUCT\"}",
                "{\"issueKind\":\"BUG\",\"rootCause\":\"NOPE\"}",
                "{\"issueKind\":")) {
            mvc.perform(as(admin, classify(inquiryId).content(body)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                    .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
        }

        // 분류와 감사 기록이 남지 않아야됨
        assertThat(jdbc.queryForObject("SELECT issue_kind FROM user_inquiries WHERE public_id = ?", String.class,
                inquiryId)).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM admin_action_logs WHERE admin_id = ?", Long.class, admin))
                .isZero();
    }

    @Test
    void unknownInquiryIsNotFound() throws Exception {
        mvc.perform(as(admin(), classify(UUID.randomUUID()).content("{\"issueKind\":\"BUG\",\"rootCause\":\"PRODUCT\"}")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("INQUIRY_NOT_FOUND"));
    }

    private static MockHttpServletRequestBuilder classify(UUID inquiryId) {
        return patch("/api/v1/admin/inquiries/" + inquiryId + "/analysis").servletPath("/api/v1")
                .contentType(MediaType.APPLICATION_JSON);
    }

    private static MockHttpServletRequestBuilder as(long adminId, MockHttpServletRequestBuilder request) {
        return request.with(csrf()).with(authentication(new UsernamePasswordAuthenticationToken(new AdminPrincipal(adminId), null,
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN")))));
    }

    private UUID inquiry(long userId) {
        return jdbc.queryForObject("""
                INSERT INTO user_inquiries(user_id, type, content, status)
                VALUES (?, 'OTHER', '분류 테스트', 'PENDING') RETURNING public_id
                """, UUID.class, userId);
    }

    private long user() {
        String name = "t" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        return jdbc.queryForObject("INSERT INTO users(username, status) VALUES (?, 'ACTIVE') RETURNING id", Long.class, name);
    }

    private long admin() {
        String name = "t" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        return jdbc.queryForObject("""
                INSERT INTO admins(username, password_hash, role, status)
                VALUES (?, 'test-only', 'STAFF', 'ACTIVE') RETURNING id
                """, Long.class, name);
    }
}
