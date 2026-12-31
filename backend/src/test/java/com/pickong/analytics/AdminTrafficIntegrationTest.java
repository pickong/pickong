package com.pickong.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.pickong.TestcontainersConfiguration;
import com.pickong.analytics.application.dto.InflowReport;
import com.pickong.analytics.application.dto.RetentionReport;
import com.pickong.analytics.application.port.in.TrafficQueryUseCase;
import com.pickong.common.error.BusinessException;
import com.pickong.common.security.AdminPrincipal;
import com.pickong.common.security.LoginUser;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/** 유입과 재방문 (#472). 시계는 2026-12-07 12:00 한국 시간 */
@SpringBootTest(properties = {"pickong.analytics.ga4.property-id=", "pickong.analytics.ga4.credentials-base64="})
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, AdminTrafficIntegrationTest.FixedClock.class})
@Transactional
class AdminTrafficIntegrationTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 7);
    private static final LocalDate ASOF = LocalDate.of(2026, 12, 6);

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClock {
        @Bean
        @Primary
        Clock trafficClock() {
            return Clock.fixed(Instant.parse("2026-12-07T03:00:00Z"), ZoneOffset.UTC);
        }
    }

    @Autowired
    private TrafficQueryUseCase traffic;
    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;

    private long adminId;

    @BeforeEach
    void setUp() {
        adminId = jdbc.queryForObject(
                "INSERT INTO admins(username,password_hash,role,status) VALUES (?,'test-only','OPERATOR','ACTIVE') RETURNING id",
                Long.class, "tr-" + UUID.randomUUID().toString().substring(0, 8));
        long early = user("2026-01-03T03:00:00Z");
        long signedUp = user("2026-12-02T03:00:00Z");
        long returned = user("2026-11-24T03:00:00Z");
        long later = user("2026-12-05T03:00:00Z");
        user("2026-12-03T03:00:00Z");
        user("2026-11-25T03:00:00Z");
        long december = user("2026-01-01T03:00:00Z");
        long november = user("2026-01-02T03:00:00Z");

        UUID browser = UUID.randomUUID();
        visit(LocalDate.of(2026, 12, 1), UUID.randomUUID(), null, "instagram.com", "2026-12-01T00:00:00Z");
        visit(LocalDate.of(2026, 12, 2), browser, null, null, "2026-12-02T00:00:00Z");
        visit(LocalDate.of(2026, 12, 2), browser, early, "instagram.com", "2026-12-02T01:00:00Z");
        visit(LocalDate.of(2026, 12, 2), UUID.randomUUID(), signedUp, "instagram.com", "2026-12-02T02:00:00Z");
        visit(LocalDate.of(2026, 12, 2), UUID.randomUUID(), returned, "newsletter", "2026-12-02T03:00:00Z");
        visit(LocalDate.of(2026, 12, 2), UUID.randomUUID(), null, null, "2026-12-02T04:00:00Z");
        UUID signupBrowser = UUID.randomUUID();
        visit(LocalDate.of(2026, 12, 4), signupBrowser, null, "naver.com", "2026-12-04T00:00:00Z");
        visit(LocalDate.of(2026, 12, 5), signupBrowser, later, null, "2026-12-05T00:00:00Z");
        UUID member = UUID.randomUUID();
        visit(LocalDate.of(2026, 12, 6), member, null, null, "2026-12-06T00:00:00Z");
        visit(LocalDate.of(2026, 12, 6), member, december, "instagram.com", "2026-12-06T01:00:00Z");
        visit(LocalDate.of(2026, 12, 6), UUID.randomUUID(), null, "t.co", "2026-12-06T02:00:00Z");
        visit(LocalDate.of(2026, 12, 7), UUID.randomUUID(), null, null, "2026-12-07T00:00:00Z");
        visit(LocalDate.of(2026, 11, 28), UUID.randomUUID(), null, "google.com", "2026-11-28T00:00:00Z");
        visit(LocalDate.of(2026, 11, 30), UUID.randomUUID(), null, "instagram.com", "2026-11-30T00:00:00Z");
        visit(LocalDate.of(2026, 11, 10), UUID.randomUUID(), november, null, "2026-11-10T00:00:00Z");
        UUID shared = UUID.randomUUID();
        visit(LocalDate.of(2026, 12, 4), shared, early, "a.com", "2026-12-04T02:00:00Z");
        long sharedSignup = user("2026-12-04T03:00:00Z");
        visit(LocalDate.of(2026, 12, 4), shared, sharedSignup, null, "2026-12-04T03:00:00Z");
    }

    @Test
    @DisplayName("기간 합계는 출처 합과 같고, 일별 출처는 그날 첫 방문이다")
    void inflowSumsMatch() {
        InflowReport report = traffic.inflow(7);

        assertThat(report.from()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(report.to()).isEqualTo(TODAY);
        assertThat(report.daily()).hasSize(7);
        assertThat(report.visitors()).isEqualTo(10);
        assertThat(report.previousVisitors()).isEqualTo(2);
        assertThat(report.signups()).isEqualTo(4);
        assertThat(report.previousSignups()).isEqualTo(2);
        assertThat(report.sources().stream().mapToLong(InflowReport.Source::visitors).sum()).isEqualTo(report.visitors());
        assertThat(report.sources().stream().mapToLong(InflowReport.Source::signups).sum()).isEqualTo(report.signups());
        assertThat(report.sources().stream().mapToLong(InflowReport.Source::previousVisitors).sum())
                .isEqualTo(report.previousVisitors());
        assertThat(report.daily()).allSatisfy(day -> assertThat(day.bySource().values().stream().mapToLong(Long::longValue).sum())
                .isEqualTo(day.visitors()));

        assertThat(source(report, null)).containsExactly(4L, 2L, 0L);
        assertThat(source(report, "a.com")).containsExactly(1L, 0L, 0L);
        assertThat(source(report, "instagram.com")).containsExactly(2L, 1L, 1L);
        assertThat(source(report, "naver.com")).containsExactly(1L, 1L, 0L);
        assertThat(source(report, "newsletter")).containsExactly(1L, 0L, 0L);
        assertThat(source(report, "t.co")).containsExactly(1L, 0L, 0L);
        assertThat(source(report, "google.com")).containsExactly(0L, 0L, 1L);
        assertThat(report.sources()).extracting(InflowReport.Source::source)
                .containsExactly(null, "instagram.com", "naver.com", "a.com", "newsletter", "t.co", "google.com");

        InflowReport.Day second = report.daily().get(1);
        assertThat(second.date()).isEqualTo(LocalDate.of(2026, 12, 2));
        assertThat(second.visitors()).isEqualTo(4);
        assertThat(second.bySource()).containsEntry("", 2L).containsEntry("instagram.com", 1L).containsEntry("newsletter", 1L);
        assertThat(report.daily().get(4).bySource()).containsExactlyEntriesOf(java.util.Map.of("", 1L));
        assertThat(report.daily().get(2).visitors()).isZero();
    }

    @Test
    @DisplayName("활성 회원은 어제까지 포함하고, 끝나지 않은 주는 재방문에 없다")
    void retentionWeeksAreClosed() {
        RetentionReport report = traffic.retention();

        assertThat(report.asOf()).isEqualTo(ASOF);
        assertThat(report.dau()).isEqualTo(1);
        assertThat(report.wau()).isEqualTo(6);
        assertThat(report.mau()).isEqualTo(7);
        assertThat(report.dau()).isLessThanOrEqualTo(report.wau());
        assertThat(report.wau()).isLessThanOrEqualTo(report.mau());
        assertThat(report.daily()).hasSize(30);
        assertThat(report.daily().getFirst().date()).isEqualTo(LocalDate.of(2026, 11, 7));
        assertThat(report.daily().getLast().date()).isEqualTo(ASOF);
        assertThat(day(report, LocalDate.of(2026, 12, 2))).containsExactly(3L, 1L);
        assertThat(day(report, LocalDate.of(2026, 12, 6))).containsExactly(1L, 1L);
        assertThat(day(report, LocalDate.of(2026, 12, 5))).containsExactly(1L, 0L);
        assertThat(day(report, LocalDate.of(2026, 12, 3))).containsExactly(0L, 0L);

        assertThat(report.cohorts()).hasSize(8);
        assertThat(report.cohorts().getFirst().weekStart()).isEqualTo(LocalDate.of(2026, 10, 19));
        assertThat(report.cohorts().getLast().weekStart()).isEqualTo(TODAY);
        assertThat(report.cohorts()).allSatisfy(cohort -> {
            assertThat(cohort.weekStart().getDayOfWeek()).isEqualTo(java.time.DayOfWeek.MONDAY);
            assertThat(cohort.retained()).allSatisfy(kept -> assertThat(kept).isBetween(0L, cohort.size()));
        });
        assertThat(cohort(report, LocalDate.of(2026, 11, 16)).retained()).containsExactly(0L, 0L);
        assertThat(cohort(report, LocalDate.of(2026, 11, 23))).satisfies(cohort -> {
            assertThat(cohort.size()).isEqualTo(2);
            assertThat(cohort.retained()).containsExactly(1L);
        });
        assertThat(cohort(report, LocalDate.of(2026, 11, 30))).satisfies(cohort -> {
            assertThat(cohort.size()).isEqualTo(4);
            assertThat(cohort.retained()).isEmpty();
        });
        assertThat(cohort(report, TODAY).size()).isZero();
    }

    @Test
    @DisplayName("기본 기간은 30일이고 7, 30, 90 밖은 거절한다")
    void rejectsOtherPeriods() throws Exception {
        InflowReport month = traffic.inflow(30);
        assertThat(month.days()).isEqualTo(30);
        assertThat(month.from()).isEqualTo(LocalDate.of(2026, 11, 8));
        assertThat(month.daily()).hasSize(30);
        assertThatThrownBy(() -> traffic.inflow(14)).isInstanceOf(BusinessException.class);

        mvc.perform(get("/api/v1/admin/stats/inflow?days=14").servletPath("/api/v1").with(authentication(admin())))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/admin/stats/inflow?days=abc").servletPath("/api/v1").with(authentication(admin())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
        mvc.perform(asUser(get("/api/v1/admin/stats/inflow").servletPath("/api/v1"))).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("관리자는 유입과 재방문을 본다")
    void adminCanRead() throws Exception {
        String inflow = mvc.perform(get("/api/v1/admin/stats/inflow?days=7").servletPath("/api/v1").with(authentication(admin())))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(((Number) JsonPath.read(inflow, "$.visitors")).intValue()).isEqualTo(10);
        assertThat((String) JsonPath.read(inflow, "$.from")).isEqualTo("2026-12-01");

        String retention = mvc.perform(get("/api/v1/admin/stats/retention").servletPath("/api/v1").with(authentication(admin())))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat((String) JsonPath.read(retention, "$.asOf")).isEqualTo("2026-12-06");
        assertThat((List<?>) JsonPath.read(retention, "$.cohorts")).hasSize(8);
    }

    @Test
    void ga4ReportUsesAnalyticsPermissionsAndShowsMissingConfiguration() throws Exception {
        String path = "/api/v1/admin/stats/returning-engagement";
        mvc.perform(get(path).servletPath("/api/v1").with(authentication(admin())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NOT_CONFIGURED"))
                .andExpect(jsonPath("$.from").value("2026-11-07"))
                .andExpect(jsonPath("$.to").value("2026-12-06"))
                .andExpect(jsonPath("$.pages").isEmpty());

        mvc.perform(asUser(get(path).servletPath("/api/v1"))).andExpect(status().isForbidden());
        jdbc.update("UPDATE admins SET role = 'STAFF' WHERE id = ?", adminId);
        mvc.perform(get(path).servletPath("/api/v1").with(authentication(admin())))
                .andExpect(status().isForbidden());
    }

    private static long[] source(InflowReport report, String name) {
        InflowReport.Source source = report.sources().stream().filter(row -> java.util.Objects.equals(row.source(), name))
                .findFirst().orElseThrow();
        return new long[] {source.visitors(), source.signups(), source.previousVisitors()};
    }

    private static long[] day(RetentionReport report, LocalDate date) {
        RetentionReport.Day day = report.daily().stream().filter(row -> row.date().equals(date)).findFirst().orElseThrow();
        return new long[] {day.members(), day.guests()};
    }

    private static RetentionReport.Cohort cohort(RetentionReport report, LocalDate weekStart) {
        return report.cohorts().stream().filter(row -> row.weekStart().equals(weekStart)).findFirst().orElseThrow();
    }

    private void visit(LocalDate date, UUID visitor, Long userId, String source, String seen) {
        jdbc.update("INSERT INTO daily_visits (visit_date, visitor_id, user_id, source, first_seen_at) VALUES (?, ?, ?, ?, ?)",
                date, visitor, userId, source, OffsetDateTime.parse(seen));
    }

    private long user(String createdAt) {
        String name = "t" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        return jdbc.queryForObject("INSERT INTO users(username, status, created_at) VALUES (?, 'ACTIVE', ?) RETURNING id",
                Long.class, name, OffsetDateTime.parse(createdAt));
    }

    private UsernamePasswordAuthenticationToken admin() {
        return new UsernamePasswordAuthenticationToken(new AdminPrincipal(adminId), null,
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
    }

    private MockHttpServletRequestBuilder asUser(MockHttpServletRequestBuilder request) {
        long member = user("2026-12-07T03:00:00Z");
        return request.with(authentication(new UsernamePasswordAuthenticationToken(new LoginUser(member), null,
                List.of(new SimpleGrantedAuthority("ROLE_USER")))));
    }
}
