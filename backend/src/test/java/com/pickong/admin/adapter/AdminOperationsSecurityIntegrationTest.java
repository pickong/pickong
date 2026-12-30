package com.pickong.admin.adapter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.pickong.TestcontainersConfiguration;
import com.pickong.common.security.AdminPrincipal;
import com.pickong.common.security.LoginUser;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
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

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class AdminOperationsSecurityIntegrationTest {

    /** 관리자 이상이 보는 조회 API (댓글 관리는 스태프도, 감사 기록은 최고 관리자만) */
    private static final List<String> ADMIN_APIS = List.of("/admin/stats", "/admin/stats/withdrawals",
            "/admin/stats/contents", "/admin/stats/usage", "/admin/stats/regions", "/admin/stats/activity",
            "/admin/stats/heatmap", "/admin/system-status", "/admin/comments");

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("비로그인은 401, 일반 회원은 403")
    void rejectsNonAdmins() throws Exception {
        long member = user();
        for (String path : paths()) {
            mvc.perform(api(path)).andExpect(status().isUnauthorized());
            mvc.perform(api(path).with(authentication(new UsernamePasswordAuthenticationToken(new LoginUser(member), null,
                    List.of(new SimpleGrantedAuthority("ROLE_USER")))))).andExpect(status().isForbidden());
        }
    }

    @Test
    @DisplayName("스태프는 분석 · 운영 상태가 403이고 댓글 관리만 본다. 관리자는 감사 기록만 403, 최고 관리자는 모두 본다 (#502)")
    void separatesRoles() throws Exception {
        long staff = admin("STAFF");
        long operator = admin("OPERATOR");
        long superAdmin = admin("SUPER_ADMIN");
        for (String path : ADMIN_APIS) {
            mvc.perform(as(staff, api(path))).andExpect(path.equals("/admin/comments") ? status().isOk() : status().isForbidden());
            mvc.perform(as(operator, api(path))).andExpect(status().isOk());
        }
        mvc.perform(as(staff, api("/admin/audit-logs"))).andExpect(status().isForbidden());
        mvc.perform(as(operator, api("/admin/audit-logs"))).andExpect(status().isForbidden());
        mvc.perform(as(superAdmin, api("/admin/audit-logs"))).andExpect(status().isOk());
    }

    @Test
    @DisplayName("감사 기록 선택 필터는 없어도 되고, 날짜 · 쪽 번호 형식이 틀리면 400 INVALID_INPUT")
    void auditLogOptionalFiltersAndInvalidInput() throws Exception {
        long superAdmin = admin("SUPER_ADMIN");

        mvc.perform(as(superAdmin, api("/admin/audit-logs"))).andExpect(status().isOk());
        mvc.perform(as(superAdmin, api("/admin/audit-logs").param("from", "abc")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
        mvc.perform(as(superAdmin, api("/admin/audit-logs").param("page", "abc")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
    }

    @Test
    @DisplayName("감사 기록 CSV 다운로드는 최고 관리자만 204로 한 건 남긴다")
    void exportRequiresSuperAdmin() throws Exception {
        long cs = admin("STAFF");
        long operator = admin("OPERATOR");
        long superAdmin = admin("SUPER_ADMIN");
        String body = "{\"action\":\"SANCTION_USER\",\"adminUsername\":\"ops\",\"from\":\"2026-12-01\",\"to\":\"2026-12-05\",\"rowCount\":4,\"truncated\":false}";

        mvc.perform(post("/api/v1/admin/audit-logs/export").servletPath("/api/v1").contentType(MediaType.APPLICATION_JSON)
                .content(body).with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(as(cs, export(body))).andExpect(status().isForbidden());
        mvc.perform(as(operator, export(body))).andExpect(status().isForbidden());
        mvc.perform(as(superAdmin, post("/api/v1/admin/audit-logs/export").servletPath("/api/v1")
                .contentType(MediaType.APPLICATION_JSON).content(body))).andExpect(status().isForbidden());
        mvc.perform(as(superAdmin, export(body))).andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM admin_action_logs WHERE admin_id = ? AND action_type = 'ADMIN_AUDIT_LOG_CSV_EXPORT'",
                Integer.class, superAdmin)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT admin_id FROM admin_action_logs WHERE action_type = 'ADMIN_AUDIT_LOG_CSV_EXPORT' AND admin_id = ?",
                Long.class, superAdmin)).isEqualTo(superAdmin);
    }

    @Test
    @DisplayName("댓글을 숨기면 감사 기록에 사유와 함께 남는다")
    void hidingCommentIsAudited() throws Exception {
        long author = user();
        long feed = jdbc.queryForObject("INSERT INTO feeds (user_id, content) VALUES (?, '글') RETURNING id", Long.class, author);
        long comment = jdbc.queryForObject("INSERT INTO comments (feed_id, user_id, content) VALUES (?, ?, '광고') RETURNING id",
                Long.class, feed, author);
        long superAdmin = admin("SUPER_ADMIN");
        String adminName = jdbc.queryForObject("SELECT username FROM admins WHERE id = ?", String.class, superAdmin);

        mvc.perform(as(superAdmin, patch("/api/v1/admin/comments/{id}", comment).servletPath("/api/v1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"hidden\":true,\"reason\":\"광고 댓글\"}").with(csrf())))
                .andExpect(status().isNoContent());

        String body = mvc.perform(as(superAdmin, get("/api/v1/admin/audit-logs").servletPath("/api/v1")
                        .param("adminUsername", adminName)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat((String) JsonPath.read(body, "$.items[0].actionType")).isEqualTo("HIDE_CONTENT");
        assertThat((String) JsonPath.read(body, "$.items[0].targetType")).isEqualTo("COMMENT");
        assertThat((String) JsonPath.read(body, "$.items[0].reason")).isEqualTo("광고 댓글");
    }

    @Test
    void statsCountActiveMembersAndOnlyExistingHiddenContent() throws Exception {
        long author = user();
        long admin = admin("OPERATOR");
        long feed = jdbc.queryForObject("""
                INSERT INTO feeds (user_id, content, hidden_at) VALUES (?, '숨김', now()) RETURNING id
                """, Long.class, author);
        jdbc.update("INSERT INTO comments (feed_id, user_id, content, hidden_at) VALUES (?, ?, '숨김 댓글', now())",
                feed, author);
        jdbc.update("INSERT INTO comments (feed_id, user_id, content, hidden_at, deleted_at) VALUES (?, ?, '삭제 댓글', now(), now())",
                feed, author);
        jdbc.update("""
                INSERT INTO user_sanctions(user_id,type,reason,admin_id,created_at)
                VALUES (?, 'WARNING', '첫 경고', ?, now() - interval '1 day'), (?, 'WARNING', '다시 경고', ?, now())
                """, author, admin, author, admin);
        jdbc.update("""
                INSERT INTO user_sanctions(user_id,type,reason,admin_id,created_at,suspended_until)
                VALUES (?, 'SUSPEND', '만료됨', ?, now() - interval '8 days', now() - interval '1 day')
                """, user(), admin);
        String body = mvc.perform(as(admin, api("/admin/stats"))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(((Number) JsonPath.read(body, "$.sanctionedUsers")).longValue()).isEqualTo(1);
        assertThat(((Number) JsonPath.read(body, "$.hiddenContents")).longValue()).isEqualTo(2);
    }

    private static List<String> paths() {
        return java.util.stream.Stream.concat(ADMIN_APIS.stream(), java.util.stream.Stream.of("/admin/audit-logs")).toList();
    }

    private static MockHttpServletRequestBuilder export(String body) {
        return post("/api/v1/admin/audit-logs/export").servletPath("/api/v1")
                .contentType(MediaType.APPLICATION_JSON).content(body).with(csrf());
    }

    private static MockHttpServletRequestBuilder api(String path) {
        return get("/api/v1" + path).servletPath("/api/v1");
    }

    private static MockHttpServletRequestBuilder as(long adminId, MockHttpServletRequestBuilder request) {
        return request.with(authentication(new UsernamePasswordAuthenticationToken(new AdminPrincipal(adminId), null,
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN")))));
    }

    private long user() {
        return jdbc.queryForObject("INSERT INTO users (username) VALUES (?) RETURNING id", Long.class,
                "sec_" + UUID.randomUUID().toString().substring(0, 8));
    }

    private long admin(String role) {
        return jdbc.queryForObject(
                "INSERT INTO admins (username, password_hash, role, status) VALUES (?, 'test-only', ?, 'ACTIVE') RETURNING id",
                Long.class, "ops-" + UUID.randomUUID().toString().substring(0, 8), role);
    }
}
