package com.pickong.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.pickong.TestcontainersConfiguration;
import com.pickong.analytics.application.port.in.VisitUseCase;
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

/** 방문 기록과 관리자 통계 (#428) */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class VisitStatsIntegrationTest {

    /**
     * 오늘(한국 날짜). 앱은 방문 날짜를 한국 시간으로 저장하므로(VisitService.today) DB의 CURRENT_DATE와 비교하면 안 됨.
     * CI의 DB는 UTC라 한국 시간 00:00~09:00에는 CURRENT_DATE가 하루 전이 되어 테스트가 실패했음
     */
    private static final String TODAY = "(now() AT TIME ZONE 'Asia/Seoul')::date";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    VisitUseCase visits;

    @Test
    @DisplayName("비로그인 방문은 하루에 한 번만 남고 처음 출처를 유지한다")
    void recordsOncePerDay() throws Exception {
        UUID visitor = UUID.randomUUID();
        mvc.perform(visit(visitor, "Instagram.com")).andExpect(status().isNoContent());
        mvc.perform(visit(visitor, "other.example")).andExpect(status().isNoContent());

        assertThat(sources(visitor)).containsExactly("instagram.com");
    }

    @Test
    @DisplayName("비로그인으로 온 뒤 같은 날 로그인하면 회원 행이 따로 남고 방문자는 한 명으로 센다")
    void anonymousThenLogin() throws Exception {
        long me = user();
        UUID visitor = UUID.randomUUID();
        mvc.perform(visit(visitor, null)).andExpect(status().isNoContent());
        mvc.perform(asUser(me, visit(visitor, null))).andExpect(status().isNoContent());

        assertThat(jdbc.queryForList("SELECT user_id FROM daily_visits WHERE visitor_id = ?", Long.class, visitor))
                .containsExactlyInAnyOrder(null, me);
        assertThat(jdbc.queryForObject("SELECT count(DISTINCT visitor_id) FROM daily_visits WHERE visitor_id = ?",
                Long.class, visitor)).isEqualTo(1);
    }

    @Test
    @DisplayName("탈퇴하면 같은 브라우저의 비로그인 기록도 식별자가 바뀐다")
    void anonymizesAnonymousRowsOfSameBrowser() throws Exception {
        long me = user();
        UUID mine = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        mvc.perform(visit(mine, null)).andExpect(status().isNoContent());
        mvc.perform(asUser(me, visit(mine, null))).andExpect(status().isNoContent());
        mvc.perform(visit(other, null)).andExpect(status().isNoContent());

        visits.anonymize(me);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM daily_visits WHERE visitor_id = ?", Long.class, mine)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM daily_visits WHERE visitor_id = ?", Long.class, other)).isEqualTo(1);
    }

    @Test
    @DisplayName("로그인 방문은 회원이 남고, 주소 모양의 출처는 버린다")
    void recordsMember() throws Exception {
        long me = user();
        UUID visitor = UUID.randomUUID();
        mvc.perform(asUser(me, visit(visitor, "https://a.example/?q=secret"))).andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject("SELECT user_id FROM daily_visits WHERE visitor_id = ?", Long.class, visitor)).isEqualTo(me);
        assertThat(sources(visitor)).containsExactly((String) null);
    }

    @Test
    @DisplayName("CSRF 토큰이 없으면 403, 식별자가 없으면 400")
    void guards() throws Exception {
        mvc.perform(post("/api/v1/visits").servletPath("/api/v1").contentType(MediaType.APPLICATION_JSON)
                .content("{\"visitorId\":\"" + UUID.randomUUID() + "\"}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/visits").servletPath("/api/v1").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("visitorId는 필수입니다."));
    }

    @Test
    @DisplayName("출처가 200자를 넘거나 본문 형식이 틀리면 400 INVALID_INPUT")
    void rejectsInvalidVisitBody() throws Exception {
        mvc.perform(post("/api/v1/visits").servletPath("/api/v1").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"visitorId\":\"" + UUID.randomUUID() + "\",\"source\":\"" + "a".repeat(201) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("source는 200자 이하여야 합니다."));
        mvc.perform(post("/api/v1/visits").servletPath("/api/v1").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"visitorId\":\"not-a-uuid\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
        mvc.perform(post("/api/v1/visits").servletPath("/api/v1").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
    }

    @Test
    @DisplayName("탈퇴해도 같은 브라우저의 하루 방문자 수는 1명으로 남는다")
    void anonymizeKeepsOneVisitorPerDay() throws Exception {
        long me = user();
        UUID visitor = UUID.randomUUID();
        mvc.perform(visit(visitor, "app")).andExpect(status().isNoContent());
        mvc.perform(asUser(me, visit(visitor, "app"))).andExpect(status().isNoContent());
        jdbc.update("INSERT INTO daily_visits (visit_date, visitor_id, user_id, source) VALUES (" + TODAY + " - 1, ?, ?, 'app')",
                visitor, me);

        assertThat(distinctVisitors(visitor, TODAY)).isEqualTo(1);
        assertThat(distinctVisitors(visitor, TODAY + " - 1")).isEqualTo(1);

        visits.anonymize(me);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM daily_visits WHERE visitor_id = ?", Long.class, visitor)).isZero();
        assertThat(count("SELECT count(*) FROM daily_visits WHERE user_id IS NOT NULL")).isZero();
        assertThat(count("SELECT count(*) FROM daily_visits")).isEqualTo(2);
        assertThat(count("SELECT count(DISTINCT visitor_id) FROM daily_visits")).isEqualTo(1);
        assertThat(count("SELECT count(DISTINCT visitor_id) FROM daily_visits WHERE visit_date = " + TODAY)).isEqualTo(1);
        assertThat(count("SELECT count(DISTINCT visitor_id) FROM daily_visits WHERE visit_date = " + TODAY + " - 1")).isEqualTo(1);
    }

    @Test
    @DisplayName("탈퇴하면 회원과 브라우저 연결을 모두 끊고 방문 수는 남는다")
    void anonymizes() throws Exception {
        long me = user();
        UUID visitor = UUID.randomUUID();
        mvc.perform(asUser(me, visit(visitor, null))).andExpect(status().isNoContent());

        visits.anonymize(me);

        assertThat(count("SELECT count(*) FROM daily_visits")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM daily_visits WHERE user_id IS NOT NULL")).isZero();
        assertThat(sources(visitor)).isEmpty();
    }

    @Test
    @DisplayName("보관 기간이 지난 기록만 지운다")
    void purges() {
        jdbc.update("INSERT INTO daily_visits (visit_date, visitor_id) VALUES (" + TODAY + " - 500, ?)", UUID.randomUUID());
        jdbc.update("INSERT INTO daily_visits (visit_date, visitor_id) VALUES (" + TODAY + " - 30, ?)", UUID.randomUUID());

        assertThat(visits.purgeExpired()).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM daily_visits")).isEqualTo(1);
    }

    @Test
    @DisplayName("관리자 통계는 최근 14일을 빈 날까지 주고, 회원에게는 403")
    void stats() throws Exception {
        mvc.perform(visit(UUID.randomUUID(), null)).andExpect(status().isNoContent());
        mvc.perform(visit(UUID.randomUUID(), null)).andExpect(status().isNoContent());
        long admin = jdbc.queryForObject(
                "INSERT INTO admins(username,password_hash,role,status) VALUES (?,'test-only','OPERATOR','ACTIVE') RETURNING id",
                Long.class, "stats-" + UUID.randomUUID().toString().substring(0, 8));

        String body = mvc.perform(get("/api/v1/admin/stats").servletPath("/api/v1").with(authentication(
                        new UsernamePasswordAuthenticationToken(new AdminPrincipal(admin), null,
                                List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(((Number) JsonPath.read(body, "$.todayVisitors")).intValue()).isEqualTo(2);
        assertThat((List<?>) JsonPath.read(body, "$.dailyVisitors")).hasSize(14);
        assertThat(((Number) JsonPath.read(body, "$.dailyVisitors[0].count")).intValue()).isZero();
        for (String field : List.of("pendingRefunds", "scheduledSettlements", "sanctionedUsers", "hiddenContents")) {
            assertThat(((Number) JsonPath.read(body, "$." + field)).longValue()).isZero();
        }

        mvc.perform(asUser(user(), get("/api/v1/admin/stats").servletPath("/api/v1"))).andExpect(status().isForbidden());
    }

    private MockHttpServletRequestBuilder visit(UUID visitor, String source) {
        String value = source == null ? "null" : "\"" + source + "\"";
        return post("/api/v1/visits").servletPath("/api/v1").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"visitorId\":\"" + visitor + "\",\"source\":" + value + "}");
    }

    private MockHttpServletRequestBuilder asUser(long userId, MockHttpServletRequestBuilder request) {
        return request.with(authentication(new UsernamePasswordAuthenticationToken(new LoginUser(userId), null,
                List.of(new SimpleGrantedAuthority("ROLE_USER")))));
    }

    private List<String> sources(UUID visitor) {
        return jdbc.queryForList("SELECT source FROM daily_visits WHERE visitor_id = ?", String.class, visitor);
    }

    private long distinctVisitors(UUID visitor, String daySql) {
        return jdbc.queryForObject(
                "SELECT count(DISTINCT visitor_id) FROM daily_visits WHERE visitor_id = ? AND visit_date = " + daySql,
                Long.class, visitor);
    }

    private long count(String sql) {
        return jdbc.queryForObject(sql, Long.class);
    }

    private long user() {
        String name = "v" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        return jdbc.queryForObject("INSERT INTO users(username, status) VALUES (?, 'ACTIVE') RETURNING id", Long.class, name);
    }
}
