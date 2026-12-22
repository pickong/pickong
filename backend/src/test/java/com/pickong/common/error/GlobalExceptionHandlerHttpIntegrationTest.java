package com.pickong.common.error;

import static org.assertj.core.api.Assertions.assertThat;

import com.pickong.TestcontainersConfiguration;
import com.pickong.auth.adapter.in.security.AuthCookies;
import com.pickong.auth.application.port.in.TokenUseCase;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 실제 서버(보안 필터 · 오류 디스패치 포함)에서 처리되지 않던 요청 오류가 공통 오류 형식 {status, code, message}로 나가는지 확인합니다.
 * MockMvc는 Spring Boot의 기본 오류 응답(/error)을 거치지 않으므로 실서버로 확인합니다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.address=127.0.0.1", "pickong.auth.cookie.secure=false" })
@Import(TestcontainersConfiguration.class)
class GlobalExceptionHandlerHttpIntegrationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String CSRF = "test-csrf-token";
    private static HttpClient client;

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired TokenUseCase tokens;

    @BeforeAll
    static void openClient() {
        client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
    }

    @AfterAll
    static void closeClient() {
        client.close();
    }

    @Test
    void 필수_쿼리_파라미터가_빠지면_400_INVALID_INPUT() throws Exception {
        assertError(get("/me/bookmarked-feeds", member()), 400, "INVALID_INPUT");
    }

    @Test
    void 쿼리_파라미터_타입이_틀리면_400_INVALID_INPUT() throws Exception {
        String member = member();
        assertError(get("/notifications?cursor=abc", member), 400, "INVALID_INPUT");
        assertError(get("/places?bbox=126.977,37.565,126.979,37.568&cluster=abc", member), 400, "INVALID_INPUT");
    }

    @Test
    void 경로_변수_타입이_틀리면_400_INVALID_INPUT() throws Exception {
        assertError(get("/conversations/abc/messages", member()), 400, "INVALID_INPUT");
    }

    @Test
    void 파라미터_검증_실패는_직접_쓴_메시지로_400() throws Exception {
        JsonNode body = assertError(get("/me/bookmarked-feeds?limit=0", member()), 400, "INVALID_INPUT");
        assertThat(body.path("message").asString()).isEqualTo("limit은 1 이상이어야 합니다");
    }

    @Test
    void 본문_JSON이_깨졌거나_비었으면_400_INVALID_INPUT() throws Exception {
        assertError(send("POST", "/visits", null, "{\"visitorId\":", "application/json"), 400, "INVALID_INPUT");
        assertError(send("POST", "/visits", null, "", "application/json"), 400, "INVALID_INPUT");
        assertError(send("POST", "/visits", null, "{\"visitorId\":\"not-a-uuid\"}", "application/json"), 400, "INVALID_INPUT");
    }

    @Test
    void Content_Type이_JSON이_아니면_415_UNSUPPORTED_MEDIA_TYPE() throws Exception {
        assertError(send("POST", "/visits", null, "visitorId=1", "text/plain"), 415, "UNSUPPORTED_MEDIA_TYPE");
    }

    @Test
    void 허용하지_않는_메서드는_405_METHOD_NOT_ALLOWED() throws Exception {
        assertError(send("DELETE", "/notifications/unread-count", member(), null, null), 405, "METHOD_NOT_ALLOWED");
    }

    @Test
    void 없는_경로는_로그인했으면_404_NOT_FOUND_로그인_안했으면_401() throws Exception {
        assertError(get("/no-such-path", member()), 404, "NOT_FOUND");
        assertThat(get("/no-such-path", null).statusCode()).isEqualTo(401);
    }

    private JsonNode assertError(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        JsonNode body = JSON.readTree(response.body());
        assertThat(body.properties()).extracting(java.util.Map.Entry::getKey).containsExactlyInAnyOrder("status", "code", "message");
        assertThat(body.path("status").asInt()).isEqualTo(status);
        assertThat(body.path("code").asString()).isEqualTo(code);
        assertThat(body.path("message").asString()).isNotBlank();
        return body;
    }

    private String member() {
        String username = "member" + UUID.randomUUID().toString().substring(0, 8);
        long id = jdbc.queryForObject("INSERT INTO users(username) VALUES (?) RETURNING id", Long.class, username);
        jdbc.update("INSERT INTO user_terms_agreements(user_id,terms_id,agreed_at) SELECT ?,id,now() FROM terms WHERE is_required", id);
        return AuthCookies.ACCESS_TOKEN + "=" + tokens.issue(id).accessToken();
    }

    private HttpResponse<String> get(String path, String cookies) throws Exception {
        return send("GET", path, cookies, null, null);
    }

    private HttpResponse<String> send(String method, String path, String cookies, String body, String contentType) throws Exception {
        String csrfCookie = "XSRF-TOKEN=" + CSRF;
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1" + path))
                .timeout(Duration.ofSeconds(15))
                .header("Cookie", cookies == null ? csrfCookie : cookies + "; " + csrfCookie)
                .header("X-XSRF-TOKEN", CSRF);
        if (contentType != null) request.header("Content-Type", contentType);
        request.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
