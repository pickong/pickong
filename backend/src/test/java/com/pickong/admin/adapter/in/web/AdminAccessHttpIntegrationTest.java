package com.pickong.admin.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.pickong.TestcontainersConfiguration;
import com.pickong.common.security.AdminPrincipal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/** 관리자 접속 기록(IP)과 관리자 화면 IP 차단 (#502) */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class AdminAccessHttpIntegrationTest {

    private static final String PASSWORD = "abcd1234";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("비밀번호를 초기화하면 실제 로그인 세션이 끊기고, 새 비밀번호로 다시 로그인한 세션은 통과한다")
    void passwordResetEndsRealSession() throws Exception {
        String ip = randomIp();
        long operator = admin("OPERATOR", "ACTIVE");
        long staff = admin("STAFF", "ACTIVE");
        String name = username(staff);

        MockHttpSession before = session(login(name, PASSWORD, ip).andExpect(status().isOk()));
        mvc.perform(withSession(before, get("/api/v1/admin/users"), ip)).andExpect(status().isOk());

        mvc.perform(as(operator, json(put("/api/v1/admin/accounts/{id}/password", staff), "{\"password\":\"newpass99\"}")))
                .andExpect(status().isNoContent());

        mvc.perform(withSession(before, get("/api/v1/admin/users"), ip)).andExpect(status().isUnauthorized());
        login(name, PASSWORD, ip).andExpect(status().isUnauthorized());
        MockHttpSession after = session(login(name, "newpass99", ip).andExpect(status().isOk()));
        mvc.perform(withSession(after, get("/api/v1/admin/users"), ip)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("로그인 성공 · 실패 · 로그아웃이 실제 IP와 브라우저 정보로 남고, 실패는 사유를 구분한다")
    void recordsLoginsWithRealIp() throws Exception {
        String ip = randomIp();
        long staff = admin("STAFF", "ACTIVE");
        String name = username(staff);
        long disabled = admin("STAFF", "DISABLED");

        login(name, "wrong-pass1", ip).andExpect(status().isUnauthorized());
        login(username(disabled), PASSWORD, ip).andExpect(status().isUnauthorized());
        login("nobody-" + UUID.randomUUID().toString().substring(0, 6), PASSWORD, ip).andExpect(status().isUnauthorized());
        var session = login(name, PASSWORD, ip).andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(name)).andReturn().getRequest().getSession();
        mvc.perform(post("/api/v1/admin/auth/logout").servletPath("/api/v1").session((org.springframework.mock.web.MockHttpSession) session)
                .with(csrf()).with(from(ip)).header("User-Agent", "TestBrowser/1.0")).andExpect(status().isNoContent());

        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT admin_id, event, failure_reason, ip, user_agent FROM admin_access_logs WHERE ip = ? ORDER BY id", ip);
        assertThat(rows).extracting(row -> row.get("event") + ":" + row.get("failure_reason")).containsExactly(
                "LOGIN_FAILURE:BAD_CREDENTIALS", "LOGIN_FAILURE:INACTIVE_ACCOUNT", "LOGIN_FAILURE:BAD_CREDENTIALS",
                "LOGIN_SUCCESS:null", "LOGOUT:null");
        assertThat(rows.get(0).get("admin_id")).isEqualTo(staff);
        assertThat(rows.get(2).get("admin_id")).isNull();
        assertThat(rows.get(3).get("user_agent")).isEqualTo("TestBrowser/1.0");
        assertThat(jdbc.queryForObject("SELECT last_login_at IS NOT NULL FROM admins WHERE id = ?", Boolean.class, staff)).isTrue();
    }

    @Test
    @DisplayName("차단된 IP는 관리자 API가 403 ADMIN_IP_BLOCKED이고, 로그인 시도는 BLOCKED_IP로 남는다. 회원 API는 막지 않는다")
    void blocksAdminScreensOnly() throws Exception {
        long superAdmin = admin("SUPER_ADMIN", "ACTIVE");
        long staff = admin("STAFF", "ACTIVE");
        String blocked = randomIp();

        String body = mvc.perform(as(superAdmin, json(post("/api/v1/admin/ip-blocks"),
                        "{\"ip\":\"" + blocked + "\",\"duration\":\"1D\",\"reason\":\"무차별 대입\"}")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.releasable").value(true))
                .andExpect(jsonPath("$.blockedByRole").value("SUPER_ADMIN"))
                .andReturn().getResponse().getContentAsString();
        assertThat((String) JsonPath.read(body, "$.expiresAt")).isNotNull();

        mvc.perform(as(staff, get("/api/v1/admin/users")).with(from(blocked)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_IP_BLOCKED"));
        login(username(staff), PASSWORD, blocked)
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_IP_BLOCKED"));
        assertThat(jdbc.queryForObject("SELECT failure_reason FROM admin_access_logs WHERE ip = ?", String.class, blocked))
                .isEqualTo("BLOCKED_IP");
        mvc.perform(get("/api/v1/terms/SERVICE").servletPath("/api/v1").with(from(blocked)))
                .andExpect(result -> assertThat(result.getResponse().getStatus()).isNotEqualTo(403));

        mvc.perform(as(superAdmin, json(post("/api/v1/admin/ip-blocks"),
                        "{\"ip\":\"" + blocked + "\",\"duration\":\"7D\",\"reason\":\"다시\"}")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ADMIN_IP_ALREADY_BLOCKED"));
        String audit = jdbc.queryForObject("SELECT detail FROM admin_action_logs WHERE admin_id = ? AND action_type = 'BLOCK_ADMIN_IP'",
                String.class, superAdmin);
        assertThat(audit).contains(blocked).contains("1D");
    }

    @Test
    @DisplayName("지금 내 IP는 막을 수 없고, IP 형식과 기간 값을 검사한다. 스태프는 403")
    void validatesBlockRequest() throws Exception {
        long operator = admin("OPERATOR", "ACTIVE");
        String mine = randomIp();
        mvc.perform(as(operator, json(post("/api/v1/admin/ip-blocks"), "{\"ip\":\"" + mine + "\",\"duration\":\"1H\",\"reason\":\"실수\"}"))
                        .with(from(mine)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CANNOT_BLOCK_OWN_IP"));
        mvc.perform(as(operator, json(post("/api/v1/admin/ip-blocks"), "{\"ip\":\"example.com\",\"duration\":\"1H\",\"reason\":\"사유\"}")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_IP"));
        mvc.perform(as(operator, json(post("/api/v1/admin/ip-blocks"), "{\"ip\":\"" + randomIp() + "\",\"duration\":\"2D\",\"reason\":\"사유\"}")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_INPUT"));
        long staff = admin("STAFF", "ACTIVE");
        mvc.perform(as(staff, get("/api/v1/admin/ip-blocks"))).andExpect(status().isForbidden());
        mvc.perform(as(staff, get("/api/v1/admin/access-logs"))).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("관리자는 관리자가 막은 차단만 풀고, 최고 관리자가 막은 것은 최고 관리자만 푼다")
    void releaseRules() throws Exception {
        long superAdmin = admin("SUPER_ADMIN", "ACTIVE");
        long operator = admin("OPERATOR", "ACTIVE");
        long bySuper = block(superAdmin, randomIp());
        long byOperator = block(operator, randomIp());

        mvc.perform(as(operator, get("/api/v1/admin/ip-blocks")))
                .andExpect(jsonPath("$[?(@.id == " + bySuper + ")].releasable").value(false))
                .andExpect(jsonPath("$[?(@.id == " + byOperator + ")].releasable").value(true));
        mvc.perform(as(operator, delete("/api/v1/admin/ip-blocks/{id}", bySuper).with(csrf()))).andExpect(status().isForbidden());
        mvc.perform(as(operator, json(delete("/api/v1/admin/ip-blocks/{id}", byOperator), "{\"reason\":\"오탐\"}")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.releaseReason").value("오탐"));
        mvc.perform(as(operator, delete("/api/v1/admin/ip-blocks/{id}", byOperator).with(csrf())))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ADMIN_IP_BLOCK_ENDED"));
        mvc.perform(as(superAdmin, delete("/api/v1/admin/ip-blocks/{id}", bySuper).with(csrf()))).andExpect(status().isOk());
        mvc.perform(as(superAdmin, get("/api/v1/admin/ip-blocks").param("status", "ENDED")))
                .andExpect(jsonPath("$[?(@.id == " + byOperator + ")].releasedBy").value(username(operator)));
    }

    @Test
    @DisplayName("기간이 지난 차단은 막지 않고, 같은 IP를 다시 막을 수 있다")
    void expiredBlocks() throws Exception {
        long superAdmin = admin("SUPER_ADMIN", "ACTIVE");
        long staff = admin("STAFF", "ACTIVE");
        String ip = randomIp();
        jdbc.update("""
                INSERT INTO admin_ip_blocks (ip, reason, blocked_by, blocked_by_role, created_at, expires_at)
                VALUES (?, '지난 차단', ?, 'SUPER_ADMIN', now() - interval '2 hours', now() - interval '1 hour')
                """, ip, superAdmin);
        mvc.perform(as(staff, get("/api/v1/admin/users")).with(from(ip))).andExpect(status().isOk());
        block(superAdmin, ip);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM admin_ip_blocks WHERE ip = ? AND released_at IS NULL", Long.class, ip))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("관리자는 본인 · 스태프 · 없는 아이디의 접속 기록만 보고, 지금 차단된 IP를 표시한다")
    void accessLogVisibility() throws Exception {
        long superAdmin = admin("SUPER_ADMIN", "ACTIVE");
        long operator = admin("OPERATOR", "ACTIVE");
        long staff = admin("STAFF", "ACTIVE");
        String ip = randomIp();
        login(username(superAdmin), PASSWORD, ip).andExpect(status().isOk());
        login(username(staff), PASSWORD, ip).andExpect(status().isOk());
        login("ghost-" + UUID.randomUUID().toString().substring(0, 6), PASSWORD, ip).andExpect(status().isUnauthorized());
        block(superAdmin, ip);

        String seen = mvc.perform(as(operator, get("/api/v1/admin/access-logs").param("ip", ip)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<String> names = JsonPath.read(seen, "$.items[*].username");
        assertThat(names).hasSize(2).contains(username(staff)).doesNotContain(username(superAdmin));
        List<Boolean> blocked = JsonPath.read(seen, "$.items[*].ipBlocked");
        assertThat(blocked).containsOnly(true);

        mvc.perform(as(superAdmin, get("/api/v1/admin/access-logs").param("ip", ip))).andExpect(jsonPath("$.items.length()").value(3));
        mvc.perform(as(superAdmin, get("/api/v1/admin/access-logs").param("adminId", String.valueOf(staff))))
                .andExpect(jsonPath("$.items[0].event").value("LOGIN_SUCCESS"))
                .andExpect(jsonPath("$.items[0].adminRole").value("STAFF"));
        mvc.perform(as(superAdmin, get("/api/v1/admin/access-logs").param("event", "NOPE"))).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("접속 기록 선택 필터는 없어도 되고, 날짜 · 쪽 번호 형식과 깨진 본문은 400 INVALID_INPUT")
    void accessLogOptionalFiltersAndInvalidInput() throws Exception {
        long operator = admin("OPERATOR", "ACTIVE");

        mvc.perform(as(operator, get("/api/v1/admin/access-logs"))).andExpect(status().isOk());
        mvc.perform(as(operator, get("/api/v1/admin/access-logs").param("from", "abc")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
        mvc.perform(as(operator, get("/api/v1/admin/access-logs").param("page", "abc")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
        mvc.perform(as(operator, json(post("/api/v1/admin/ip-blocks"), "{")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
    }

    private long block(long adminId, String ip) throws Exception {
        String body = mvc.perform(as(adminId, json(post("/api/v1/admin/ip-blocks"),
                        "{\"ip\":\"" + ip + "\",\"duration\":\"PERMANENT\",\"reason\":\"테스트\"}")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    private org.springframework.test.web.servlet.ResultActions login(String name, String password, String ip) throws Exception {
        return mvc.perform(post("/api/v1/admin/auth/login").servletPath("/api/v1").with(csrf()).with(from(ip))
                .header("User-Agent", "TestBrowser/1.0").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + name + "\",\"password\":\"" + password + "\"}"));
    }

    private static MockHttpSession session(org.springframework.test.web.servlet.ResultActions login) {
        return (MockHttpSession) login.andReturn().getRequest().getSession();
    }

    private static MockHttpServletRequestBuilder withSession(MockHttpSession session, MockHttpServletRequestBuilder request, String ip) {
        return request.servletPath("/api/v1").session(session).with(from(ip));
    }

    /** MockMvc에는 Tomcat Valve가 적용된 뒤의 주소를 전달합니다. */
    private static org.springframework.test.web.servlet.request.RequestPostProcessor from(String ip) {
        return request -> {
            request.setRemoteAddr(ip);
            return request;
        };
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body).with(csrf());
    }

    private static MockHttpServletRequestBuilder as(long adminId, MockHttpServletRequestBuilder request) {
        return request.servletPath("/api/v1").with(authentication(new UsernamePasswordAuthenticationToken(
                new AdminPrincipal(adminId), null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")))));
    }

    private long admin(String role, String status) {
        return jdbc.queryForObject(
                "INSERT INTO admins (username, password_hash, role, status) VALUES (?, ?, ?, ?) RETURNING id",
                Long.class, "acs" + UUID.randomUUID().toString().substring(0, 8), new BCryptPasswordEncoder().encode(PASSWORD),
                role, status);
    }

    private String username(long id) {
        return jdbc.queryForObject("SELECT username FROM admins WHERE id = ?", String.class, id);
    }

    /** 테스트끼리 겹치지 않는 공인 주소 (문서용 대역 203.0.113.0/24 · 198.51.100.0/24) */
    private static String randomIp() {
        var random = java.util.concurrent.ThreadLocalRandom.current();
        return (random.nextBoolean() ? "203.0.113." : "198.51.100.") + random.nextInt(1, 255);
    }
}
