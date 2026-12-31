package com.pickong.admin.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/** 관리자 · 스태프 계정 관리와 역할별 인가 (#502) */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class AdminAccountHttpIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("최고 관리자는 관리자 · 스태프를, 관리자는 스태프만 만든다. 최고 관리자는 만들 수 없고 스태프는 메뉴 자체가 403")
    void createsAccountsByHierarchy() throws Exception {
        long superAdmin = admin("SUPER_ADMIN");
        long operator = admin("OPERATOR");
        long staff = admin("STAFF");
        String name = unique("ops");

        String body = mvc.perform(as(superAdmin, json(post("/api/v1/admin/accounts"),
                        "{\"username\":\"" + name + "\",\"password\":\"abcd1234\",\"role\":\"OPERATOR\"}")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("OPERATOR"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.manageable").value(true))
                .andReturn().getResponse().getContentAsString();
        long created = Long.parseLong(JsonPath.read(body, "$.id"));
        String hash = jdbc.queryForObject("SELECT password_hash FROM admins WHERE id = ?", String.class, created);
        assertThat(new BCryptPasswordEncoder().matches("abcd1234", hash)).isTrue();
        assertThat(jdbc.queryForObject("SELECT created_by FROM admins WHERE id = ?", Long.class, created)).isEqualTo(superAdmin);

        mvc.perform(as(operator, json(post("/api/v1/admin/accounts"),
                        "{\"username\":\"" + unique("stf") + "\",\"password\":\"abcd1234\",\"role\":\"STAFF\"}")))
                .andExpect(status().isCreated());
        mvc.perform(as(operator, json(post("/api/v1/admin/accounts"),
                        "{\"username\":\"" + unique("ops") + "\",\"password\":\"abcd1234\",\"role\":\"OPERATOR\"}")))
                .andExpect(status().isForbidden());
        mvc.perform(as(superAdmin, json(post("/api/v1/admin/accounts"),
                        "{\"username\":\"" + unique("sup") + "\",\"password\":\"abcd1234\",\"role\":\"SUPER_ADMIN\"}")))
                .andExpect(status().isForbidden());
        mvc.perform(as(staff, json(post("/api/v1/admin/accounts"),
                        "{\"username\":\"" + unique("stf") + "\",\"password\":\"abcd1234\",\"role\":\"STAFF\"}")))
                .andExpect(status().isForbidden());
        mvc.perform(as(staff, get("/api/v1/admin/accounts"))).andExpect(status().isForbidden());

        mvc.perform(as(superAdmin, json(post("/api/v1/admin/accounts"),
                        "{\"username\":\"" + name + "\",\"password\":\"abcd1234\",\"role\":\"STAFF\"}")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ADMIN_USERNAME_TAKEN"));
        mvc.perform(as(superAdmin, json(post("/api/v1/admin/accounts"),
                        "{\"username\":\"" + unique("stf") + "\",\"password\":\"short1\",\"role\":\"STAFF\"}")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_ADMIN_PASSWORD"));
    }

    @Test
    @DisplayName("관리자는 본인과 스태프만 보고, 다른 관리자 · 최고 관리자 상세는 404")
    void operatorSeesSelfAndStaffOnly() throws Exception {
        long superAdmin = admin("SUPER_ADMIN");
        long operator = admin("OPERATOR");
        long otherOperator = admin("OPERATOR");
        long staff = admin("STAFF");

        String body = mvc.perform(as(operator, get("/api/v1/admin/accounts"))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<String> ids = JsonPath.read(body, "$[*].id");
        assertThat(ids).contains(String.valueOf(operator), String.valueOf(staff))
                .doesNotContain(String.valueOf(superAdmin), String.valueOf(otherOperator));
        List<Boolean> self = JsonPath.read(body, "$[?(@.id == '" + operator + "')].self");
        assertThat(self).containsExactly(true);

        mvc.perform(as(operator, get("/api/v1/admin/accounts/{id}", otherOperator))).andExpect(status().isNotFound());
        mvc.perform(as(operator, get("/api/v1/admin/accounts/{id}", superAdmin))).andExpect(status().isNotFound());
        mvc.perform(as(superAdmin, get("/api/v1/admin/accounts/{id}", otherOperator)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.manageable").value(true))
                .andExpect(jsonPath("$.roleChangeable").value(true));
    }

    @Test
    @DisplayName("정지된 스태프는 다음 요청부터 401, 해제하면 다시 쓴다. 자기 자신과 같은 등급은 정지할 수 없다")
    void suspendsAndRestores() throws Exception {
        long operator = admin("OPERATOR");
        long otherOperator = admin("OPERATOR");
        long staff = admin("STAFF");

        mvc.perform(as(operator, json(post("/api/v1/admin/accounts/{id}/suspend", staff), "{\"reason\":\" \"}")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_ADMIN_REASON"));
        mvc.perform(as(operator, json(post("/api/v1/admin/accounts/{id}/suspend", staff), "{\"reason\":\"오처리 반복\"}")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISABLED"))
                .andExpect(jsonPath("$.statusReason").value("오처리 반복"));
        mvc.perform(as(staff, get("/api/v1/admin/users"))).andExpect(status().isUnauthorized());

        mvc.perform(as(operator, json(post("/api/v1/admin/accounts/{id}/suspend", staff), "{\"reason\":\"다시\"}")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ADMIN_STATUS_CONFLICT"));
        mvc.perform(as(operator, post("/api/v1/admin/accounts/{id}/restore", staff).with(csrf())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"));
        mvc.perform(as(staff, get("/api/v1/admin/users"))).andExpect(status().isOk());

        mvc.perform(as(operator, json(post("/api/v1/admin/accounts/{id}/suspend", operator), "{\"reason\":\"본인\"}")))
                .andExpect(status().isForbidden());
        mvc.perform(as(operator, json(post("/api/v1/admin/accounts/{id}/suspend", otherOperator), "{\"reason\":\"동급\"}")))
                .andExpect(status().isNotFound());

        List<String> actions = jdbc.queryForList("SELECT action_type FROM admin_action_logs WHERE admin_id = ? "
                + "AND target_type = 'ADMIN' AND target_id = ? ORDER BY id", String.class, operator, staff);
        assertThat(actions).containsExactly("SUSPEND_ADMIN_ACCOUNT", "RESTORE_ADMIN_ACCOUNT");
    }

    @Test
    @DisplayName("삭제는 되돌릴 수 없고 행과 작업 기록은 남는다. 역할 변경은 최고 관리자만")
    void deletesAndChangesRole() throws Exception {
        long superAdmin = admin("SUPER_ADMIN");
        long operator = admin("OPERATOR");
        long staff = admin("STAFF");

        mvc.perform(as(operator, json(patch("/api/v1/admin/accounts/{id}/role", staff), "{\"role\":\"OPERATOR\"}")))
                .andExpect(status().isForbidden());
        mvc.perform(as(superAdmin, json(patch("/api/v1/admin/accounts/{id}/role", staff), "{\"role\":\"OPERATOR\"}")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("OPERATOR"));
        mvc.perform(as(superAdmin, json(patch("/api/v1/admin/accounts/{id}/role", staff), "{\"role\":\"SUPER_ADMIN\"}")))
                .andExpect(status().isForbidden());

        mvc.perform(as(superAdmin, json(delete("/api/v1/admin/accounts/{id}", operator), "{\"reason\":\"퇴사\"}")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DELETED"))
                .andExpect(jsonPath("$.manageable").value(false));
        mvc.perform(as(superAdmin, post("/api/v1/admin/accounts/{id}/restore", operator).with(csrf())))
                .andExpect(status().isConflict());
        mvc.perform(as(operator, get("/api/v1/admin/users"))).andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("SELECT status FROM admins WHERE id = ?", String.class, operator)).isEqualTo("DELETED");
    }

    @Test
    @DisplayName("비밀번호 초기화는 해시를 바꾸고 그 관리자의 기존 세션을 끊으며, 기록에 비밀번호를 남기지 않는다")
    void resetsPassword() throws Exception {
        long operator = admin("OPERATOR");
        long staff = admin("STAFF");
        mvc.perform(as(staff, get("/api/v1/admin/users"))).andExpect(status().isOk());

        mvc.perform(as(operator, json(put("/api/v1/admin/accounts/{id}/password", staff), "{\"password\":\"newpass99\"}")))
                .andExpect(status().isNoContent());
        String hash = jdbc.queryForObject("SELECT password_hash FROM admins WHERE id = ?", String.class, staff);
        assertThat(new BCryptPasswordEncoder().matches("newpass99", hash)).isTrue();
        assertThat(jdbc.queryForObject("SELECT session_version FROM admins WHERE id = ?", Integer.class, staff)).isEqualTo(1);
        // 초기화 전에 로그인한 세션(버전 0)은 끊기고, 새 비밀번호로 다시 로그인한 세션(버전 1)은 통과합니다.
        mvc.perform(as(staff, get("/api/v1/admin/users"))).andExpect(status().isUnauthorized());
        mvc.perform(as(new AdminPrincipal(staff, 1), get("/api/v1/admin/users"))).andExpect(status().isOk());
        mvc.perform(as(operator, get("/api/v1/admin/users"))).andExpect(status().isOk());
        String detail = jdbc.queryForObject("SELECT COALESCE(detail, '') || COALESCE(reason, '') FROM admin_action_logs "
                + "WHERE admin_id = ? AND action_type = 'RESET_ADMIN_PASSWORD'", String.class, operator);
        assertThat(detail).doesNotContain("newpass99");
    }

    @Test
    @DisplayName("상세의 작업 기록에는 그 관리자가 한 일만 최신순으로 나온다")
    void listsActionsOfOneAdmin() throws Exception {
        long operator = admin("OPERATOR");
        long staff = admin("STAFF");
        long otherStaff = admin("STAFF");
        long member = user();

        mvc.perform(as(staff, json(post("/api/v1/admin/users/{id}/sanctions", member), "{\"type\":\"WARNING\",\"reason\":\"욕설\"}")))
                .andExpect(status().isCreated());
        mvc.perform(as(otherStaff, json(post("/api/v1/admin/users/{id}/sanctions", member), "{\"type\":\"WARNING\",\"reason\":\"광고\"}")))
                .andExpect(status().isCreated());

        String body = mvc.perform(as(operator, get("/api/v1/admin/accounts/{id}/actions", staff)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<String> reasons = JsonPath.read(body, "$.items[*].reason");
        assertThat(reasons).containsExactly("욕설");
        assertThat((String) JsonPath.read(body, "$.items[0].targetName")).startsWith("@");
        mvc.perform(as(operator, get("/api/v1/admin/accounts/{id}", staff)))
                .andExpect(jsonPath("$.actionCount").value(1));
    }

    @Test
    @DisplayName("계정 작업 기록의 쪽 번호 형식과 깨진 본문은 400 INVALID_INPUT")
    void rejectsInvalidAccountInput() throws Exception {
        long operator = admin("OPERATOR");
        long staff = admin("STAFF");

        mvc.perform(as(operator, get("/api/v1/admin/accounts/{id}/actions", staff).param("page", "abc")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
        mvc.perform(as(operator, json(post("/api/v1/admin/accounts"), "{")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
    }

    @Test
    @DisplayName("스태프는 경고 · 기간 정지만 하고 영구 정지는 403, 분석 · 크리에이터 · 환불 메뉴는 403")
    void staffLimits() throws Exception {
        long staff = admin("STAFF");
        long member = user();

        mvc.perform(as(staff, json(post("/api/v1/admin/users/{id}/sanctions", member), "{\"type\":\"BAN\",\"reason\":\"스팸\"}")))
                .andExpect(status().isForbidden());
        mvc.perform(as(staff, json(post("/api/v1/admin/users/{id}/sanctions", member),
                        "{\"type\":\"SUSPEND_7\",\"reason\":\"스팸\"}")))
                .andExpect(status().isCreated());
        for (String path : List.of("/admin/stats", "/admin/stats/usage", "/admin/system-status", "/admin/terms",
                "/admin/creators/apply", "/admin/refunds", "/admin/sales/monthly", "/admin/audit-logs")) {
            mvc.perform(as(staff, get("/api/v1" + path).servletPath("/api/v1"))).andExpect(status().isForbidden());
        }
        for (String path : List.of("/admin/users", "/admin/feeds", "/admin/comments", "/admin/reports?status=PENDING",
                "/admin/place-submissions", "/admin/places")) {
            mvc.perform(as(staff, get("/api/v1" + path).servletPath("/api/v1"))).andExpect(status().isOk());
        }
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body).with(csrf());
    }

    private static MockHttpServletRequestBuilder as(long adminId, MockHttpServletRequestBuilder request) {
        return as(new AdminPrincipal(adminId), request);
    }

    private static MockHttpServletRequestBuilder as(AdminPrincipal admin, MockHttpServletRequestBuilder request) {
        return request.servletPath("/api/v1").with(authentication(new UsernamePasswordAuthenticationToken(
                admin, null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")))));
    }

    private long admin(String role) {
        return jdbc.queryForObject(
                "INSERT INTO admins (username, password_hash, role, status) VALUES (?, 'test-only', ?, 'ACTIVE') RETURNING id",
                Long.class, unique("acc"), role);
    }

    private long user() {
        return jdbc.queryForObject("INSERT INTO users (username) VALUES (?) RETURNING id", Long.class,
                "acc_" + UUID.randomUUID().toString().substring(0, 8));
    }

    private static String unique(String prefix) {
        return prefix + UUID.randomUUID().toString().substring(0, 8);
    }
}
