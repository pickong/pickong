package com.pickong.notification.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pickong.TestcontainersConfiguration;
import com.pickong.auth.adapter.in.security.AuthCookies;
import com.pickong.auth.application.port.in.TokenUseCase;
import jakarta.servlet.http.Cookie;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** /me/devices 통합 테스트 (#383, common 5.21). 실제 PostgreSQL(V58) · 보안 필터 · 쿠키를 그대로 거칩니다. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class DeviceIntegrationTest {

    private static final String PATH = "/api/v1/me/devices";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TokenUseCase tokenUseCase;


    private long me;
    private long other;
    private Cookie myCookie;
    private Cookie otherCookie;

    @BeforeEach
    void setUp() {
        me = insertUser();
        other = insertUser();
        myCookie = new Cookie(AuthCookies.ACCESS_TOKEN, tokenUseCase.issue(me).accessToken());
        otherCookie = new Cookie(AuthCookies.ACCESS_TOKEN, tokenUseCase.issue(other).accessToken());
    }

    @AfterEach
    void cleanUp() {
        // user_devices는 ON DELETE CASCADE, refresh_tokens는 아니라 먼저 지움
        jdbc.update("DELETE FROM refresh_tokens WHERE user_id IN (?, ?)", me, other);
        jdbc.update("DELETE FROM users WHERE id IN (?, ?)", me, other);
    }

    @Test
    @DisplayName("등록: 처음이면 기기별 푸시가 켜지고, 응답에 토큰은 없음. 목록에 나옴")
    void register() throws Exception {
        register(myCookie, "token-1", "WEB", "Chrome · macOS")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").isString())
                .andExpect(jsonPath("$.name").value("Chrome · macOS"))
                .andExpect(jsonPath("$.platform").value("WEB"))
                .andExpect(jsonPath("$.pushEnabled").value(true))
                .andExpect(jsonPath("$.lastActiveAt").exists())
                .andExpect(jsonPath("$.createdAt").exists())
                .andExpect(jsonPath("$.token").doesNotExist());

        mvc.perform(get(PATH).servletPath("/api/v1").cookie(myCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("Chrome · macOS"));
    }

    @Test
    @DisplayName("같은 토큰을 다시 등록하면 한 행이고, 내 기기면 꺼 둔 기기별 푸시를 그대로 둠")
    void reRegisterKeepsPushSetting() throws Exception {
        String id = idOf(register(myCookie, "token-1", "WEB", "Chrome"));
        mvc.perform(patch(PATH + "/" + id).servletPath("/api/v1").with(csrf()).cookie(myCookie)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"pushEnabled\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pushEnabled").value(false));

        register(myCookie, "token-1", "WEB", "Chrome 2")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.name").value("Chrome 2"))
                .andExpect(jsonPath("$.pushEnabled").value(false));
        assertThat(count("token-1")).isEqualTo(1);
    }

    @Test
    @DisplayName("다른 회원의 토큰을 등록하면(같은 브라우저에서 다른 계정) 나에게 옮기고 기기별 푸시를 켬")
    void transferFromOtherUser() throws Exception {
        String id = idOf(register(otherCookie, "shared", "WEB", "Chrome"));
        jdbc.update("UPDATE user_devices SET push_enabled = FALSE WHERE id = ?", Long.parseLong(id));

        register(myCookie, "shared", "WEB", "Chrome")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pushEnabled").value(true));

        assertThat(jdbc.queryForObject("SELECT user_id FROM user_devices WHERE device_token = 'shared'", Long.class)).isEqualTo(me);
        mvc.perform(get(PATH).servletPath("/api/v1").cookie(otherCookie))
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    @DisplayName("10대를 넘으면 가장 오래 쓰지 않은 기기를 지움")
    void keepsLatestTen() throws Exception {
        for (int i = 0; i < 10; i++) {
            register(myCookie, "t-" + i, "ANDROID", "폰 " + i).andExpect(status().isOk());
        }
        jdbc.update("UPDATE user_devices SET last_active_at = now() - interval '1 day' WHERE device_token = 't-3'");

        register(myCookie, "t-new", "IOS", "새 폰").andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_devices WHERE user_id = ?", Integer.class, me))
                .isEqualTo(10);
        assertThat(count("t-3")).isZero();
        assertThat(count("t-new")).isEqualTo(1);
    }

    @Test
    @DisplayName("이름: 비면 플랫폼 이름, 50자 넘으면 자름")
    void name() throws Exception {
        register(myCookie, "a", "IOS", "  ").andExpect(jsonPath("$.name").value("iOS 앱"));
        register(myCookie, "b", "WEB", null).andExpect(jsonPath("$.name").value("웹 브라우저"));
        register(myCookie, "c", "ANDROID", "가".repeat(60)).andExpect(jsonPath("$.name").value("가".repeat(50)));
    }

    @Test
    @DisplayName("등록 오류: 토큰이 없거나 1,024자를 넘으면 INVALID_DEVICE_TOKEN, 모르는 플랫폼이면 INVALID_DEVICE_PLATFORM")
    void registerErrors() throws Exception {
        register(myCookie, " ", "WEB", "x").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_DEVICE_TOKEN"));
        register(myCookie, "x".repeat(1025), "WEB", "x").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_DEVICE_TOKEN"));
        register(myCookie, "t", "web", "x").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_DEVICE_PLATFORM"));
        register(myCookie, "t", null, "x").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_DEVICE_PLATFORM"));
    }

    @Test
    @DisplayName("켬/끔: true · false가 아니면 400 INVALID_INPUT, 남의 기기면 404 DEVICE_NOT_FOUND")
    void updateErrors() throws Exception {
        String id = idOf(register(otherCookie, "theirs", "WEB", "x"));
        String mine = idOf(register(myCookie, "mine", "WEB", "x"));

        mvc.perform(patch(PATH + "/" + mine).servletPath("/api/v1").with(csrf()).cookie(myCookie)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"pushEnabled\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
        mvc.perform(post(PATH).servletPath("/api/v1").with(csrf()).cookie(myCookie)
                        .contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
        mvc.perform(post(PATH).servletPath("/api/v1").with(csrf()).cookie(myCookie)
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
        mvc.perform(patch(PATH + "/" + mine).servletPath("/api/v1").with(csrf()).cookie(myCookie)
                        .contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
        mvc.perform(patch(PATH + "/" + id).servletPath("/api/v1").with(csrf()).cookie(myCookie)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"pushEnabled\":false}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DEVICE_NOT_FOUND"));
    }

    @Test
    @DisplayName("등록 해제: 내 기기는 204로 지우고, 남의 기기 · 없는 기기는 404")
    void remove() throws Exception {
        String theirs = idOf(register(otherCookie, "theirs", "WEB", "x"));
        String mine = idOf(register(myCookie, "mine", "WEB", "x"));

        mvc.perform(delete(PATH + "/" + mine).servletPath("/api/v1").with(csrf()).cookie(myCookie))
                .andExpect(status().isNoContent());
        mvc.perform(delete(PATH + "/" + mine).servletPath("/api/v1").with(csrf()).cookie(myCookie))
                .andExpect(status().isNotFound());
        mvc.perform(delete(PATH + "/" + theirs).servletPath("/api/v1").with(csrf()).cookie(myCookie))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DEVICE_NOT_FOUND"));
        assertThat(count("theirs")).isEqualTo(1);
    }

    @Test
    @DisplayName("로그인하지 않으면 401")
    void requiresLogin() throws Exception {
        mvc.perform(get(PATH).servletPath("/api/v1")).andExpect(status().isUnauthorized());
        mvc.perform(post(PATH).servletPath("/api/v1").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"t\",\"platform\":\"WEB\"}")).andExpect(status().isUnauthorized());
    }

    private ResultActions register(Cookie cookie, String token, String platform, String name) throws Exception {
        String body = "{\"token\":" + json(token) + ",\"platform\":" + json(platform) + ",\"name\":" + json(name) + "}";
        return mvc.perform(post(PATH).servletPath("/api/v1").with(csrf()).cookie(cookie)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static String json(String value) {
        return value == null ? "null" : "\"" + value + "\"";
    }

    private static String idOf(ResultActions result) throws Exception {
        String body = result.andReturn().getResponse().getContentAsString();
        return body.replaceAll(".*\"id\":\"(\\d+)\".*", "$1");
    }

    private int count(String token) {
        return jdbc.queryForObject("SELECT count(*) FROM user_devices WHERE device_token = ?", Integer.class, token);
    }

    private long insertUser() {
        String username = "d" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        return jdbc.queryForObject("INSERT INTO users (username, email) VALUES (?, ?) RETURNING id",
                Long.class, username, username + "@example.com");
    }
}
