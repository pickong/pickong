package com.pickong.place.adapter.in.web.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pickong.TestcontainersConfiguration;
import com.pickong.auth.adapter.in.security.AuthCookies;
import com.pickong.auth.application.port.in.TokenUseCase;
import com.pickong.common.security.AdminPrincipal;
import com.pickong.place.application.dto.AdminPlaceDetail.BusinessHours;
import com.pickong.place.application.dto.AdminPlaceDetail.HoursException;
import com.pickong.place.application.dto.AdminPlaceSummary;
import com.pickong.place.application.port.out.AdminPlaceQueryPort;
import jakarta.servlet.http.Cookie;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = "spring.datasource.hikari.pool-name=admin-place-query-tests")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class AdminPlaceQueryIntegrationTest {

    private static final String PATH = "/api/v1/admin/places";
    private static final String EXAMPLE_ID = "6f335aff-6bb4-4b32-8d04-98fcbaef1042";
    private static final LocalDate EXCEPTION_DATE = LocalDate.of(2026, 12, 25);

    @Autowired JdbcTemplate jdbc;
    @Autowired AdminPlaceQueryPort port;
    @Autowired MockMvc mvc;
    @Autowired TokenUseCase tokens;

    @Nested
    class Persistence {

        @Test
        void listsOnlyActivePublicPlacesInStableOrder() {
            UUID system = insertPlace(UUID.randomUUID(), "SYSTEM", "PUBLIC", false);
            insertPlace(UUID.randomUUID(), "SYSTEM", "PRIVATE", false);
            UUID custom = insertPlace(UUID.randomUUID(), "CUSTOM", "PUBLIC", false);
            UUID extracted = insertPlace(UUID.randomUUID(), "AI_EXTRACTED", "PUBLIC", false);
            insertPlace(UUID.randomUUID(), "SYSTEM", "PUBLIC", true);
            UUID legacy = insertPlace(UUID.randomUUID(), "OLD_IMPORT", "PUBLIC", false);

            assertThat(port.findActivePublicPlaces()).extracting(AdminPlaceSummary::id)
                    .containsExactly(system, custom, extracted, legacy);
            assertThat(port.findActivePublicPlaces().getLast())
                    .isEqualTo(new AdminPlaceSummary(legacy, "찜콩 카페", null, "CAFE", "OLD_IMPORT", null));
        }

        @Test
        void returnsAnEmptyListWhenOnlyHiddenPlacesExist() {
            UUID hidden = insertPlace(UUID.randomUUID(), "SYSTEM", "PRIVATE", false);
            UUID deleted = insertPlace(UUID.randomUUID(), "SYSTEM", "PUBLIC", true);

            assertThat(port.findActivePublicPlaces()).isEmpty();
            assertThat(port.findActivePublicPlace(hidden)).isEmpty();
            assertThat(port.findActivePublicPlace(deleted)).isEmpty();
            assertThat(port.findActivePublicPlace(UUID.randomUUID())).isEmpty();
        }

        @Test
        void detailUsesPublicIdAndReturnsOnlyThatPlacesSchedulesInOrder() {
            UUID id = insertPlace(UUID.randomUUID(), "OLD_IMPORT", "PUBLIC", false);
            UUID other = insertPlace(UUID.randomUUID(), "SYSTEM", "PUBLIC", false);
            seedSchedules(id);
            weekly(other, 0, 600, 660, false);
            exception(other, EXCEPTION_DATE.minusDays(1), false, 600, 660, "Other place");

            var detail = port.findActivePublicPlace(id).orElseThrow();
            assertThat(detail.summary().id()).isEqualTo(id);
            assertThat(detail.summary().sourceType()).isEqualTo("OLD_IMPORT");
            assertThat(detail.lat()).isEqualTo(37.5665);
            assertThat(detail.lng()).isEqualTo(126.978);
            assertThat(detail.businessHours()).containsExactly(
                    new BusinessHours(1, 1080, 1560, false),
                    new BusinessHours(3, 0, 0, true),
                    new BusinessHours(6, 0, 1440, false));
            assertThat(detail.hoursExceptions()).containsExactly(
                    new HoursException(EXCEPTION_DATE, true, null, null, null),
                    new HoursException(EXCEPTION_DATE.plusDays(1), false, 1200, 1560, "연장 영업"));
        }

        @Test
        void detailReturnsEmptySchedulesForAnUnregisteredPlace() {
            UUID id = insertPlace(UUID.randomUUID(), "SYSTEM", "PUBLIC", false);
            var detail = port.findActivePublicPlace(id).orElseThrow();

            assertThat(detail.businessHours()).isEmpty();
            assertThat(detail.hoursExceptions()).isEmpty();
        }
    }

    @Nested
    class Api {

        @Test
        void listIsAnUnwrappedArrayWithOnlyTheSummaryFields() throws Exception {
            insertPlace(UUID.fromString(EXAMPLE_ID), "SYSTEM", "PUBLIC", false);
            insertPlace(UUID.randomUUID(), "SYSTEM", "PRIVATE", false);
            insertPlace(UUID.randomUUID(), "SYSTEM", "PUBLIC", true);

            asAdmin(PATH, insertAdmin("OPERATOR", "ACTIVE")).andExpect(status().isOk())
                    .andExpect(content().json("""
                            [{"id":"6f335aff-6bb4-4b32-8d04-98fcbaef1042","name":"찜콩 카페","address":null,
                              "category":"CAFE","sourceType":"SYSTEM","imageUrl":null}]
                            """, JsonCompareMode.STRICT));
        }

        @ParameterizedTest
        @ValueSource(strings = {"SUPER_ADMIN", "OPERATOR", "STAFF"})
        void existingActiveRolesCanReadAnEmptyListWithoutCsrf(String role) throws Exception {
            asAdmin(PATH, insertAdmin(role, "ACTIVE")).andExpect(status().isOk())
                    .andExpect(content().json("[]", JsonCompareMode.STRICT));
        }

        @Test
        void listAndDetailAllowPublicPlacesFromOtherSources() throws Exception {
            long admin = insertAdmin("OPERATOR", "ACTIVE");
            for (String source : List.of("CUSTOM", "AI_EXTRACTED", "OLD_IMPORT")) {
                UUID id = insertPlace(UUID.randomUUID(), source, "PUBLIC", false);
                asAdmin(PATH + "/" + id, admin).andExpect(status().isOk())
                        .andExpect(jsonPath("$.id").value(id.toString()))
                        .andExpect(jsonPath("$.sourceType").value(source))
                        .andExpect(jsonPath("$.businessHours").isEmpty())
                        .andExpect(jsonPath("$.hoursExceptions").isEmpty());
            }
            asAdmin(PATH, admin).andExpect(status().isOk())
                    .andExpect(jsonPath("$", hasSize(3)))
                    .andExpect(jsonPath("$[0].sourceType").value("CUSTOM"))
                    .andExpect(jsonPath("$[1].sourceType").value("AI_EXTRACTED"))
                    .andExpect(jsonPath("$[2].sourceType").value("OLD_IMPORT"));
        }

        @Test
        void detailReturnsIsoDatesAndPreservesMinutesAndNullableKeys() throws Exception {
            UUID id = insertPlace(UUID.fromString(EXAMPLE_ID), "SYSTEM", "PUBLIC", false);
            seedSchedules(id);

            asAdmin(PATH + "/" + id, insertAdmin("OPERATOR", "ACTIVE")).andExpect(status().isOk())
                    .andExpect(content().json("""
                            {"id":"6f335aff-6bb4-4b32-8d04-98fcbaef1042","name":"찜콩 카페","address":null,
                             "category":"CAFE","sourceType":"SYSTEM","imageUrl":null,"visibility":"PUBLIC","lat":37.5665,
                             "lng":126.978,"businessHours":[
                               {"dayOfWeek":1,"openTime":1080,"closeTime":1560,"closed":false},
                               {"dayOfWeek":3,"openTime":0,"closeTime":0,"closed":true},
                               {"dayOfWeek":6,"openTime":0,"closeTime":1440,"closed":false}
                             ],"hoursExceptions":[
                               {"exceptionDate":"2026-12-25","closed":true,"openTime":null,"closeTime":null,"note":null},
                               {"exceptionDate":"2026-12-26","closed":false,"openTime":1200,"closeTime":1560,"note":"연장 영업"}
                             ]}
                            """, JsonCompareMode.STRICT));
        }

        @ParameterizedTest
        @ValueSource(strings = {"not-a-uuid", "1-1-1-1-1", "1"})
        void invalidPlaceIdUsesTheCommonBadRequestResponse(String id) throws Exception {
            asAdmin(PATH + "/" + id, insertAdmin("OPERATOR", "ACTIVE"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400))
                    .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                    .andExpect(jsonPath("$.message").isString());
        }

        @Test
        void unavailablePlacesShareTheSameNotFoundResponse() throws Exception {
            long admin = insertAdmin("OPERATOR", "ACTIVE");
            UUID hidden = insertPlace(UUID.randomUUID(), "SYSTEM", "PRIVATE", false);
            UUID deleted = insertPlace(UUID.randomUUID(), "SYSTEM", "PUBLIC", true);

            for (UUID id : List.of(hidden, deleted, UUID.randomUUID())) {
                asAdmin(PATH + "/" + id, admin).andExpect(status().isNotFound())
                        .andExpect(content().json("""
                                {"status":404,"code":"PLACE_NOT_FOUND","message":"장소를 찾을 수 없습니다."}
                                """, JsonCompareMode.STRICT));
            }
        }

        @Test
        void anEmptyPostgisPointCannotBeStored() {
            // 빈 점은 (0, 0)으로 바뀌어 보일 위험이 있어 DB가 거절합니다 (V202612080020)
            UUID id = insertPlace(UUID.randomUUID(), "SYSTEM", "PUBLIC", false);
            assertThatThrownBy(() -> jdbc.update(
                    "UPDATE places SET location = 'SRID=4326;POINT EMPTY'::geography WHERE public_id = ?", id))
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        }

        @ParameterizedTest
        @ValueSource(strings = {"", "/" + EXAMPLE_ID})
        void unauthenticatedAndDisabledAdminsUseTheExistingSecurityFilters(String suffix) throws Exception {
            String path = PATH + suffix;
            mvc.perform(apiGet(path)).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
            asAdmin(path, insertAdmin("OPERATOR", "DISABLED")).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        }

        @ParameterizedTest
        @ValueSource(strings = {"", "/" + EXAMPLE_ID})
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        void signedMemberCookieDoesNotGrantAdminAccess(String suffix) throws Exception {
            // The account check opens a new transaction, so its fixture must already be committed.
            long memberId = insertUser();
            try {
                Cookie member = new Cookie(AuthCookies.ACCESS_TOKEN, tokens.issue(memberId).accessToken());
                mvc.perform(apiGet(PATH + suffix).cookie(member)).andExpect(status().isForbidden())
                        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
            } finally {
                jdbc.update("DELETE FROM refresh_tokens WHERE user_id = ?", memberId);
                jdbc.update("DELETE FROM users WHERE id = ?", memberId);
            }
        }

        @Test
        void readsLeavePlaceScheduleMediaAndAuditRowsUntouched() throws Exception {
            long admin = insertAdmin("OPERATOR", "ACTIVE");
            UUID id = insertPlace(UUID.randomUUID(), "SYSTEM", "PUBLIC", false);
            seedSchedules(id);
            long mediaId = jdbc.queryForObject("""
                    INSERT INTO media_files (user_id, status, storage_key, url)
                    VALUES (?, 'UPLOADED', 'fixture.jpg', 'https://example.invalid/fixture.jpg') RETURNING id
                    """, Long.class, insertUser());
            jdbc.update("UPDATE places SET image_media_id = ?, image_url = ? WHERE public_id = ?",
                    mediaId, "https://example.invalid/fixture.jpg", id);
            jdbc.update("INSERT INTO admin_action_logs (admin_id, action_type) VALUES (?, 'TEST_FIXTURE')", admin);
            var before = readOnlyTables();

            asAdmin(PATH, admin).andExpect(status().isOk());
            asAdmin(PATH + "/" + id, admin).andExpect(status().isOk())
                    .andExpect(jsonPath("$.imageUrl").value("https://example.invalid/fixture.jpg"))
                    .andExpect(jsonPath("$.imageMediaId").doesNotHaveJsonPath());

            assertThat(readOnlyTables()).isEqualTo(before);
        }
    }

    private UUID insertPlace(UUID id, String source, String visibility, boolean deleted) {
        jdbc.update("""
                INSERT INTO places (public_id, name, category, source_type, visibility, location, deleted_at)
                VALUES (?, '찜콩 카페', 'CAFE', ?, ?, ST_SetSRID(ST_MakePoint(126.978, 37.5665), 4326)::geography,
                    CASE WHEN ? THEN now() END)
                """, id, source, visibility, deleted);
        return id;
    }

    private void seedSchedules(UUID id) {
        weekly(id, 6, 0, 1440, false);
        weekly(id, 3, 0, 0, true);
        weekly(id, 1, 1080, 1560, false);
        exception(id, EXCEPTION_DATE.plusDays(1), false, 1200, 1560, "연장 영업");
        exception(id, EXCEPTION_DATE, true, null, null, null);
    }

    private void weekly(UUID id, int day, int open, int close, boolean closed) {
        jdbc.update("""
                INSERT INTO place_business_hours (place_id, day_of_week, open_time, close_time, is_closed)
                SELECT id, ?, ?, ?, ? FROM places WHERE public_id = ?
                """, day, open, close, closed, id);
    }

    private void exception(UUID id, LocalDate date, boolean closed, Integer open, Integer close, String note) {
        jdbc.update("""
                INSERT INTO place_hours_exceptions (place_id, exception_date, is_closed, open_time, close_time, note)
                SELECT id, ?, ?, ?, ?, ? FROM places WHERE public_id = ?
                """, date, closed, open, close, note, id);
    }

    private Map<String, List<Map<String, Object>>> readOnlyTables() {
        Map<String, List<Map<String, Object>>> rows = new LinkedHashMap<>();
        for (String table : List.of("places", "place_business_hours", "place_hours_exceptions", "media_files",
                "admin_action_logs")) {
            rows.put(table, jdbc.queryForList("SELECT * FROM " + table + " ORDER BY id"));
        }
        return rows;
    }

    private long insertUser() {
        return jdbc.queryForObject("INSERT INTO users (username) VALUES (?) RETURNING id", Long.class,
                "test" + UUID.randomUUID().toString().substring(0, 8));
    }

    private long insertAdmin(String role, String status) {
        return jdbc.queryForObject("""
                INSERT INTO admins (username, password_hash, role, status) VALUES (?, 'test-only', ?, ?) RETURNING id
                """, Long.class, "admin-" + UUID.randomUUID(), role, status);
    }

    private ResultActions asAdmin(String path, long adminId) throws Exception {
        var admin = UsernamePasswordAuthenticationToken.authenticated(
                new AdminPrincipal(adminId), null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
        return mvc.perform(apiGet(path).with(authentication(admin)));
    }

    private static MockHttpServletRequestBuilder apiGet(String path) {
        return get(path).servletPath("/api/v1");
    }
}
