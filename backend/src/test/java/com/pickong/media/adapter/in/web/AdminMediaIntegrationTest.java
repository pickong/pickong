package com.pickong.media.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static com.pickong.media.domain.vo.MediaPurpose.ADMIN_PLACE_IMAGE;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pickong.feed.FeedTestIds;
import com.pickong.TestcontainersConfiguration;
import com.pickong.auth.adapter.in.security.AuthCookies;
import com.pickong.auth.application.port.in.TokenUseCase;
import com.pickong.common.security.AdminPrincipal;
import com.pickong.media.application.port.out.ObjectStoragePort;
import com.pickong.media.application.port.out.ObjectStoragePort.StoredObject;
import com.pickong.media.application.port.out.ObjectStoragePort.UploadUrl;
import jakarta.servlet.http.Cookie;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(properties = "spring.datasource.hikari.pool-name=admin-media-tests")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AdminMediaIntegrationTest {

    private static final String PREFIX = "/api/v1/admin/media";
    private static final String PLACES = "/api/v1/admin/places";
    private static final String ETAG = "\"fixture-etag\"";
    private static final String SUPPLIED_HEADERS = """
            {"contentType":"image/jpeg","sizeBytes":1}
            """;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired TokenUseCase tokens;
    @MockitoBean ObjectStoragePort storage;

    @BeforeEach
    void fakeStorage() {
        when(storage.isConfigured(ADMIN_PLACE_IMAGE)).thenReturn(true);
        when(storage.createUploadUrl(org.mockito.ArgumentMatchers.eq(ADMIN_PLACE_IMAGE), anyString(), anyString(), anyLong())).thenAnswer(call ->
                new UploadUrl("https://example.invalid/upload", Map.of("Content-Type", call.getArgument(2),
                        "If-None-Match", "*")));
        when(storage.publicUrl(org.mockito.ArgumentMatchers.eq(ADMIN_PLACE_IMAGE), anyString())).thenAnswer(call -> "https://example.invalid/" + call.getArgument(1));
    }

    @ParameterizedTest
    @CsvSource({"SUPER_ADMIN,image/jpeg,1", "OPERATOR,image/png,10485760", "OPERATOR,image/webp,64"})
    void issuesAnAdminOnlyStringTicket(String role, String mime, long size) throws Exception {
        long admin = admin(role, "ACTIVE");
        long id = issue(admin, mime, size);
        Map<String, Object> media = row(id);
        assertThat(media).containsEntry("admin_id", admin).containsEntry("user_id", null)
                .containsEntry("purpose", "ADMIN_PLACE_IMAGE").containsEntry("status", "PENDING")
                .containsEntry("size_bytes", size).containsEntry("url", null);
        assertThat(key(id)).startsWith("admin-places/").endsWith(switch (mime) {
            case "image/jpeg" -> ".jpg";
            case "image/png" -> ".png";
            default -> ".webp";
        });
        assertThat(key(issue(admin, mime, size))).isNotEqualTo(key(id));
    }

    @ParameterizedTest
    @CsvSource({"image/gif,1,MEDIA_TYPE_NOT_ALLOWED", "image/svg+xml,1,MEDIA_TYPE_NOT_ALLOWED",
        "image/jpeg,0,MEDIA_TOO_LARGE", "image/jpeg,-1,MEDIA_TOO_LARGE", "image/jpeg,10485761,MEDIA_TOO_LARGE"})
    void rejectsUnsupportedTypesAndSizes(String mime, long size, String code) throws Exception {
        presigned(admin("OPERATOR", "ACTIVE"), uploadBody(mime, size))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(code));
        verify(storage, never()).createUploadUrl(org.mockito.ArgumentMatchers.eq(ADMIN_PLACE_IMAGE), anyString(), anyString(), anyLong());
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{", "[]", "{\"contentType\":\"image/jpeg\",\"sizeBytes\":\"1\"}",
        "{\"contentType\":\"image/jpeg\",\"sizeBytes\":1.0}", "{\"contentType\":\"image/jpeg\",\"sizeBytes\":null}",
        "{\"contentType\":5,\"sizeBytes\":1}", "{\"contentType\":\"image/jpeg\",\"sizeBytes\":1,\"adminId\":1}"})
    void rejectsMalformedAndCoercedRequestValues(String request) throws Exception {
        presigned(admin("OPERATOR", "ACTIVE"), request)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
    }

    @Test
    void signingFailureRollsBackThePendingRecord() throws Exception {
        long admin = admin("OPERATOR", "ACTIVE");
        long existing = issue(admin, "image/jpeg", 1);
        long before = count("media_files");
        when(storage.createUploadUrl(org.mockito.ArgumentMatchers.eq(ADMIN_PLACE_IMAGE), anyString(), anyString(), anyLong())).thenThrow(new IllegalStateException());
        presigned(admin, SUPPLIED_HEADERS).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("MEDIA_STORAGE_UNAVAILABLE"));
        assertThat(count("media_files")).isEqualTo(before);
        assertThat(row(existing)).containsEntry("status", "PENDING");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/presigned", "/12/confirm"})
    void adminMediaRoutesUseExistingAuthenticationAndCsrf(String suffix) throws Exception {
        var active = auth(admin("OPERATOR", "ACTIVE"));
        mvc.perform(mediaRequest(suffix).with(authentication(active)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("INVALID_CSRF_TOKEN"));
        mvc.perform(mediaRequest(suffix).with(authentication(active)).with(csrf().useInvalidToken()))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("INVALID_CSRF_TOKEN"));
        mvc.perform(mediaRequest(suffix).with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(mediaRequest(suffix).with(csrf()).cookie(memberCookie())).andExpect(status().isForbidden());
        mvc.perform(mediaRequest(suffix).with(csrf()).with(authentication(auth(admin("OPERATOR", "DISABLED")))))
                .andExpect(status().isUnauthorized());
        mvc.perform(mediaRequest(suffix).with(csrf()).with(authentication(auth(admin("STAFF", "ACTIVE")))))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"-1", "0", "01", "1.1", "bad", "9223372036854775808"})
    void rejectsMalformedConfirmIds(String id) throws Exception {
        performAdmin(post(PREFIX + "/" + id + "/confirm"), admin("OPERATOR", "ACTIVE"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
    }

    @ParameterizedTest
    @ValueSource(strings = {"image/jpeg", "image/png", "image/webp"})
    void confirmsAllSupportedImagesIdempotently(String mime) throws Exception {
        long admin = admin("OPERATOR", "ACTIVE");
        byte[] bytes = image(mime);
        long id = issue(admin, mime, bytes.length);
        stored(id, mime, bytes);
        String key = key(id);
        for (int retry = 0; retry < 2; retry++) {
            confirm(admin, id).andExpect(status().isOk())
                    .andExpect(jsonPath("$.mediaId").value(Long.toString(id)))
                    .andExpect(jsonPath("$.contentType").value(mime))
                    .andExpect(jsonPath("$.sizeBytes").value(bytes.length))
                    .andExpect(jsonPath("$.url").value("https://example.invalid/" + key));
        }
        verify(storage).findObject(ADMIN_PLACE_IMAGE, key);
        assertThat(row(id)).containsEntry("status", "UPLOADED");
    }

    @Test
    void missingAndTemporaryStorageFailuresKeepTheTicketRetryable() throws Exception {
        long admin = admin("OPERATOR", "ACTIVE");
        byte[] bytes = image("image/png");
        long id = issue(admin, "image/png", bytes.length);
        confirm(admin, id).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("MEDIA_NOT_UPLOADED"));
        when(storage.findObject(ADMIN_PLACE_IMAGE, key(id))).thenThrow(new IllegalStateException());
        confirm(admin, id).andExpect(status().isServiceUnavailable());
        assertThat(row(id)).containsEntry("status", "PENDING");
        stored(id, "image/png", bytes);
        confirm(admin, id).andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {"mime", "size", "oversized", "signature", "truncated"})
    void mismatchesFailPermanentlyWithoutDeletingObjects(String kind) throws Exception {
        long admin = admin("OPERATOR", "ACTIVE");
        byte[] bytes = image("image/png");
        long id = issue(admin, "image/png", bytes.length);
        switch (kind) {
            case "mime" -> stored(id, "image/jpeg", bytes);
            case "size" -> stored(id, "image/png", Arrays.copyOf(bytes, bytes.length - 1));
            case "oversized" -> when(storage.findObject(ADMIN_PLACE_IMAGE, key(id)))
                    .thenReturn(Optional.of(new StoredObject(10_485_761L, "image/png", ETAG)));
            case "signature" -> {
                bytes[0] = 0;
                stored(id, "image/png", bytes);
            }
            case "truncated" -> {
                Arrays.fill(bytes, bytes.length - 12, bytes.length, (byte) 0);
                stored(id, "image/png", bytes);
            }
            default -> throw new AssertionError(kind);
        }
        confirm(admin, id).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("MEDIA_FILE_MISMATCH"));
        assertThat(row(id)).containsEntry("status", "FAILED").containsEntry("url", null);
        confirm(admin, id).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("MEDIA_UPLOAD_FAILED"));
        place(admin, id).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("MEDIA_UPLOAD_FAILED"));
        verify(storage, never()).deleteObject(org.mockito.ArgumentMatchers.any(), anyString());
    }

    @Test
    void isolatesMemberAndAdminReferencesBeforeStorageLookup() throws Exception {
        long admin = admin("OPERATOR", "ACTIVE");
        long other = admin("SUPER_ADMIN", "ACTIVE");
        long id = issue(admin, "image/jpeg", 1);
        long memberId = newMember();
        Cookie member = cookie(memberId);
        long memberImage = jdbc.queryForObject("""
                INSERT INTO media_files (user_id, status) VALUES (?, 'UPLOADED') RETURNING id
                """, Long.class, memberId);
        for (long foreign : new long[] {memberImage, Long.MAX_VALUE}) {
            confirm(admin, foreign).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("MEDIA_NOT_FOUND"));
            place(admin, foreign).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("MEDIA_NOT_FOUND"));
        }
        confirm(other, id).andExpect(status().isNotFound());
        place(other, id).andExpect(status().isNotFound());
        place(admin, id).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("MEDIA_NOT_UPLOADED"));
        mvc.perform(api(post("/api/v1/media/" + id + "/confirm")).with(csrf()).cookie(member))
                .andExpect(status().isNotFound());
        mvc.perform(feed(post("/api/v1/feeds"), member, id))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("MEDIA_NOT_FOUND"));
        mvc.perform(feed(post("/api/v1/feeds"), member, Long.MAX_VALUE)).andExpect(status().isNotFound());
        mvc.perform(feed(post("/api/v1/feeds"), member, memberImage)).andExpect(status().isOk());
        Long feedId = jdbc.queryForObject("SELECT id FROM feeds WHERE user_id = ?", Long.class, memberId);
        mvc.perform(feed(put("/api/v1/feeds/" + FeedTestIds.publicId(jdbc, feedId)), member, id)).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT media_file_id FROM feed_photos WHERE feed_id = ?", Long.class, feedId))
                .isEqualTo(memberImage);
        verify(storage, never()).findObject(org.mockito.ArgumentMatchers.eq(ADMIN_PLACE_IMAGE), anyString());
    }

    @Test
    void placesUseOnlyConfirmedOwnedImagesAndKeepSoftDeletedReferences() throws Exception {
        long admin = admin("OPERATOR", "ACTIVE");
        long id = confirmedImage(admin);
        place(admin("SUPER_ADMIN", "ACTIVE"), id).andExpect(status().isNotFound());
        String url = (String) row(id).get("url");
        String body = body(place(admin, id).andExpect(status().isCreated()).andExpect(jsonPath("$.imageUrl").value(url))
                .andExpect(jsonPath("$.imageMediaId").doesNotHaveJsonPath()));
        UUID uuid = UUID.fromString(JSON.readTree(body).get("id").asString());
        assertThat(jdbc.queryForMap("SELECT image_media_id, image_url FROM places WHERE public_id = ?", uuid))
                .containsEntry("image_media_id", id).containsEntry("image_url", url);
        String detail = body(mvc.perform(api(get(PLACES + "/" + uuid)).with(authentication(auth(admin))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.imageUrl").value(url)));
        assertThat(JSON.readTree(detail)).isEqualTo(JSON.readTree(body));
        String list = body(mvc.perform(api(get(PLACES)).with(authentication(auth(admin)))).andExpect(status().isOk()));
        assertThat(JSON.readTree(list).findValuesAsString("imageUrl")).contains(url);
        String map = body(mvc.perform(api(get("/api/v1/places")).cookie(memberCookie())
                        .param("bbox", "126.97,37.56,126.99,37.58").param("cluster", "false"))
                .andExpect(status().isOk()));
        assertThat(JSON.readTree(map).get("places").findValuesAsString("id")).contains(uuid.toString());
        jdbc.update("UPDATE places SET deleted_at = now() WHERE public_id = ?", uuid);
        place(admin, id).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLACE_IMAGE_ALREADY_LINKED"));
        verify(storage, never()).deleteObject(org.mockito.ArgumentMatchers.any(), anyString());
    }

    @ParameterizedTest
    @CsvSource({"places,image_media_id IS NULL", "place_business_hours,place_id < 0",
        "place_hours_exceptions,place_id < 0", "admin_action_logs,action_type <> 'CREATE_PLACE'"})
    void failedPlaceCreationDoesNotConsumeTheConfirmedImage(String table, String check) throws Exception {
        long admin = admin("OPERATOR", "ACTIVE");
        long id = confirmedImage(admin);
        Map<String, Object> media = row(id);
        var tables = List.of("places", "place_business_hours", "place_hours_exceptions", "admin_action_logs");
        List<Long> before = tables.stream().map(this::count).toList();
        jdbc.execute("ALTER TABLE " + table + " ADD CONSTRAINT reject_image_test CHECK (" + check + ") NOT VALID");
        try {
            place(admin, id).andExpect(status().isInternalServerError());
            assertThat(tables.stream().map(this::count).toList()).isEqualTo(before);
            assertThat(row(id)).isEqualTo(media);
        } finally {
            jdbc.execute("ALTER TABLE " + table + " DROP CONSTRAINT reject_image_test");
        }
        place(admin, id).andExpect(status().isCreated());
        verify(storage, never()).deleteObject(org.mockito.ArgumentMatchers.any(), anyString());
    }

    @Test
    void concurrentConfirmationAndAttachmentPreserveOneResult() throws Exception {
        long admin = admin("OPERATOR", "ACTIVE");
        byte[] bytes = image("image/jpeg");
        long id = issue(admin, "image/jpeg", bytes.length);
        stored(id, "image/jpeg", bytes);
        CyclicBarrier bothReading = new CyclicBarrier(2);
        when(storage.findObject(ADMIN_PLACE_IMAGE, key(id))).thenAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            bothReading.await(10, TimeUnit.SECONDS);
            return Optional.of(new StoredObject(bytes.length, "image/jpeg", ETAG));
        });
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> body(confirm(admin, id).andExpect(status().isOk())));
            var second = pool.submit(() -> body(confirm(admin, id).andExpect(status().isOk())));
            assertThat(first.get(15, TimeUnit.SECONDS)).isEqualTo(second.get(15, TimeUnit.SECONDS));
            var attachA = pool.submit(() -> place(admin, id).andReturn().getResponse().getStatus());
            var attachB = pool.submit(() -> place(admin, id).andReturn().getResponse().getStatus());
            assertThat(List.of(attachA.get(15, TimeUnit.SECONDS), attachB.get(15, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(201, 409);
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM places WHERE image_media_id = ?", Long.class, id)).isEqualTo(1L);
        assertThat(row(id)).containsEntry("status", "UPLOADED");
    }

    private long confirmedImage(long admin) throws Exception {
        byte[] bytes = image("image/png");
        long id = issue(admin, "image/png", bytes.length);
        stored(id, "image/png", bytes);
        confirm(admin, id).andExpect(status().isOk());
        return id;
    }

    private void stored(long id, String mime, byte[] bytes) {
        String key = key(id);
        org.mockito.Mockito.doReturn(Optional.of(new StoredObject(bytes.length, mime, ETAG))).when(storage).findObject(ADMIN_PLACE_IMAGE, key);
        when(storage.readRange(org.mockito.ArgumentMatchers.eq(ADMIN_PLACE_IMAGE), org.mockito.ArgumentMatchers.eq(key), org.mockito.ArgumentMatchers.eq(ETAG), anyLong(),
                anyInt())).thenAnswer(call -> {
                    int offset = Math.toIntExact(call.getArgument(3, Long.class));
                    int length = call.getArgument(4);
                    assertThat(length).isBetween(1, 32);
                    assertThat(offset + length).isLessThanOrEqualTo(bytes.length);
                    return Optional.of(Arrays.copyOfRange(bytes, offset, offset + length));
                });
    }

    private static byte[] image(String mime) throws IOException {
        if ("image/webp".equals(mime)) {
            return Base64.getDecoder().decode("UklGRiIAAABXRUJQVlA4IBYAAAAwAQCdASoBAAEAAUAmJaQAA3AA/vuU");
        }
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), mime.substring(6), bytes);
        return bytes.toByteArray();
    }

    private long issue(long admin, String mime, long size) throws Exception {
        String response = body(presigned(admin, uploadBody(mime, size)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.mediaId").isString()).andExpect(jsonPath("$.uploadHeaders.Content-Type").value(mime))
                .andExpect(jsonPath("$.uploadHeaders.If-None-Match").value("*")));
        return Long.parseLong(JSON.readTree(response).get("mediaId").asString());
    }

    private static String uploadBody(String mime, long size) {
        return """
                {"contentType":"%s","sizeBytes":%d}
                """.formatted(mime, size);
    }

    private ResultActions presigned(long admin, String request) throws Exception {
        return performAdmin(post(PREFIX + "/presigned").contentType(MediaType.APPLICATION_JSON).content(request), admin);
    }

    private ResultActions confirm(long admin, long id) throws Exception {
        return performAdmin(post(PREFIX + "/" + id + "/confirm"), admin);
    }

    private ResultActions place(long admin, long image) throws Exception {
        return performAdmin(post(PLACES).contentType(MediaType.APPLICATION_JSON).content("""
                {"name":"Photo place","address":"Address","category":"CAFE","lat":37.5665,"lng":126.978,"mediaId":"%d",
                 "businessHours":[{"dayOfWeek":1,"openTime":0,"closeTime":1440,"closed":false}],
                 "hoursExceptions":[{"exceptionDate":"2026-12-25","closed":true}]}
                """.formatted(image)), admin);
    }

    private ResultActions performAdmin(MockHttpServletRequestBuilder request, long admin) throws Exception {
        return mvc.perform(api(request).with(csrf()).with(authentication(auth(admin))));
    }

    private static MockHttpServletRequestBuilder mediaRequest(String suffix) {
        var request = api(post(PREFIX + suffix));
        return suffix.equals("/presigned") ? request.contentType(MediaType.APPLICATION_JSON).content(SUPPLIED_HEADERS) : request;
    }

    private static MockHttpServletRequestBuilder feed(MockHttpServletRequestBuilder request, Cookie member, long id) {
        return api(request).cookie(member).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"content":"a photo","visibility":"PUBLIC","mediaFileIds":[%d]}
                        """.formatted(id));
    }

    private static MockHttpServletRequestBuilder api(MockHttpServletRequestBuilder request) {
        return request.servletPath("/api/v1");
    }

    private static String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
    }

    private static UsernamePasswordAuthenticationToken auth(long admin) {
        return UsernamePasswordAuthenticationToken.authenticated(new AdminPrincipal(admin), null,
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
    }

    private Map<String, Object> row(long id) {
        return jdbc.queryForMap("SELECT * FROM media_files WHERE id = ?", id);
    }

    private String key(long id) {
        return (String) row(id).get("storage_key");
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private long admin(String role, String status) {
        return jdbc.queryForObject("""
                INSERT INTO admins (username, password_hash, role, status) VALUES (?, 'test-only', ?, ?) RETURNING id
                """, Long.class, "adm-" + UUID.randomUUID(), role, status);
    }

    private long newMember() {
        return jdbc.queryForObject("INSERT INTO users (username) VALUES (?) RETURNING id", Long.class,
                "test" + UUID.randomUUID().toString().substring(0, 8));
    }

    private Cookie memberCookie() {
        return cookie(newMember());
    }

    private Cookie cookie(long user) {
        jdbc.update("""
                INSERT INTO user_terms_agreements (user_id, terms_id, agreed_at)
                SELECT ?, id, now() FROM terms WHERE is_required
                """, user);
        return new Cookie(AuthCookies.ACCESS_TOKEN, tokens.issue(user).accessToken());
    }
}
