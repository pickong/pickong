package com.pickong.inquiry.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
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

/** VOC 개선 과제 API의 HTTP 입력 검증 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class VocImprovementHttpIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void unknownStatusOrBrokenJsonIsInvalidInputAndChangesNothing() throws Exception {
        long admin = admin();
        String created = mvc.perform(as(admin, json(post("/api/v1/admin/voc/improvements"), "{\"title\":\"설정 개선\"}")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(JsonPath.read(created, "$.id"));

        // 목록에 없는 상태와 깨진 JSON은 400 INVALID_INPUT이어야됨
        for (String body : List.of("{\"status\":\"DONE\"}", "{\"status\":")) {
            mvc.perform(as(admin, json(patch("/api/v1/admin/voc/improvements/" + id), body)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                    .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
        }

        // 상태는 OPEN 그대로, 감사 기록은 만들 때 1건만 있어야됨
        assertThat(jdbc.queryForObject("SELECT status FROM voc_improvements WHERE public_id = ?", String.class, id))
                .isEqualTo("OPEN");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM admin_action_logs WHERE admin_id = ?", Long.class, admin))
                .isEqualTo(1L);
    }

    @Test
    void invalidImprovementIdInLinkIsInvalidInputAndLinksNothing() throws Exception {
        long admin = admin();
        UUID inquiryId = inquiry(user());

        // 연결 본문의 잘못된 UUID와 깨진 JSON은 400 INVALID_INPUT이어야됨
        for (String body : List.of("{\"improvementId\":\"not-a-uuid\"}", "{\"improvementId\":")) {
            mvc.perform(as(admin, json(put("/api/v1/admin/inquiries/" + inquiryId + "/improvement"), body)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                    .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
        }

        assertThat(jdbc.queryForObject("SELECT improvement_id FROM user_inquiries WHERE public_id = ?", Long.class,
                inquiryId)).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM admin_action_logs WHERE admin_id = ?", Long.class, admin))
                .isZero();
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.servletPath("/api/v1").contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static MockHttpServletRequestBuilder as(long adminId, MockHttpServletRequestBuilder request) {
        return request.with(csrf()).with(authentication(new UsernamePasswordAuthenticationToken(new AdminPrincipal(adminId),
                null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")))));
    }

    private UUID inquiry(long userId) {
        return jdbc.queryForObject("""
                INSERT INTO user_inquiries(user_id, type, content, status)
                VALUES (?, 'OTHER', '연결 테스트', 'PENDING') RETURNING public_id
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
