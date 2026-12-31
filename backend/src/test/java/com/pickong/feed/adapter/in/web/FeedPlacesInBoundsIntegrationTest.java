package com.pickong.feed.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.pickong.TestcontainersConfiguration;
import com.pickong.common.security.LoginUser;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

/**
 * GET /feeds/places/in-bounds — 지도 범위 게시물 장소 (#300). 내가 볼 수 있는 모든 게시물에 올라간 장소만, 화면 범위 안의 것만,
 * 장소별로 묶어 돌려주는지 실제 SQL(follows · user_blocks · PostGIS 범위)로 확인합니다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class FeedPlacesInBoundsIntegrationTest {

    /** 성수동 일대 (약 9 × 11km). 장소는 이 안의 127.0525, 37.5446 */
    private static final String BBOX = "127.0,37.5,127.1,37.6";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    private long me;
    private long followee;
    private long stranger;

    @BeforeEach
    void setUp() {
        me = user();
        followee = user();
        stranger = user();
        jdbc.update("INSERT INTO follows (follower_id, followee_id) VALUES (?, ?)", me, followee);
    }

    @Test
    @DisplayName("내 글 전부 + 남의 공개 글 + 팔로우한 사람의 팔로워 공개 글의 장소는 보이고, 남의 나만 보기 · 팔로우 안 한 사람의 팔로워 공개 글은 안 보임")
    void readablePostsOnly() throws Exception {
        String mine = postWithPlace(me, "PRIVATE", place("내 나만 보기", "CAFE", 127.0525, 37.5446, "PUBLIC"));
        String publicOne = postWithPlace(stranger, "PUBLIC", place("남의 공개", "CAFE", 127.0526, 37.5447, "PUBLIC"));
        String followersOk = postWithPlace(followee, "FOLLOWERS", place("팔로우 팔로워 공개", "CAFE", 127.0527, 37.5448, "PUBLIC"));
        postWithPlace(stranger, "FOLLOWERS", place("모르는 사람 팔로워 공개", "CAFE", 127.0528, 37.5449, "PUBLIC"));
        postWithPlace(stranger, "PRIVATE", place("남의 나만 보기", "CAFE", 127.0529, 37.5450, "PUBLIC"));

        assertThat(placeNames(inBounds(me, BBOX))).containsExactlyInAnyOrder("내 나만 보기", "남의 공개", "팔로우 팔로워 공개");
        assertThat(List.of(mine, publicOne, followersOk)).allMatch(id -> id != null);
    }

    @Test
    @DisplayName("게시물에 올린 비공개 장소(내 장소)도 게시물 공개 범위를 따라 보임 (#312)")
    void privatePlaceOnPublicPost() throws Exception {
        postWithPlace(stranger, "PUBLIC", place("남의 내 장소", "PARK", 127.0525, 37.5446, "PRIVATE"));

        assertThat(placeNames(inBounds(me, BBOX))).containsExactly("남의 내 장소");
    }

    @Test
    @DisplayName("차단 사이(나를 차단한 사람 · 내가 차단한 사람 양쪽) · 숨김 · 삭제된 게시물과 삭제된 장소는 빠짐")
    void excluded() throws Exception {
        long blocker = user();
        jdbc.update("INSERT INTO user_blocks (blocker_id, blocked_id) VALUES (?, ?)", blocker, me);
        postWithPlace(blocker, "PUBLIC", place("나를 차단한 사람 글", "CAFE", 127.0525, 37.5446, "PUBLIC"));
        long blockedByMe = user();
        jdbc.update("INSERT INTO user_blocks (blocker_id, blocked_id) VALUES (?, ?)", me, blockedByMe);
        postWithPlace(blockedByMe, "PUBLIC", place("내가 차단한 사람 글", "CAFE", 127.0529, 37.5446, "PUBLIC"));
        String hidden = postWithPlace(stranger, "PUBLIC", place("숨긴 글", "CAFE", 127.0526, 37.5446, "PUBLIC"));
        jdbc.update("UPDATE feeds SET hidden_at = now() WHERE public_id = ?::uuid", hidden);
        String deleted = postWithPlace(stranger, "PUBLIC", place("지운 글", "CAFE", 127.0527, 37.5446, "PUBLIC"));
        jdbc.update("UPDATE feeds SET deleted_at = now() WHERE public_id = ?::uuid", deleted);
        long deletedPlace = place("지운 장소", "CAFE", 127.0528, 37.5446, "PUBLIC");
        postWithPlace(stranger, "PUBLIC", deletedPlace);
        jdbc.update("UPDATE places SET deleted_at = now() WHERE id = ?", deletedPlace);

        assertThat(placeNames(inBounds(me, BBOX))).isEmpty();
    }

    @Test
    @DisplayName("화면 범위 밖 장소는 빠지고, 같은 장소가 여러 게시물에 있으면 한 번만 (게시물 id는 최신 순으로 모음)")
    void boundsAndDedupe() throws Exception {
        long shared = place("같은 장소", "CAFE", 127.0525, 37.5446, "PUBLIC");
        String older = postWithPlace(stranger, "PUBLIC", shared);
        String newer = postWithPlace(me, "PUBLIC", shared);
        jdbc.update("UPDATE feeds SET created_at = now() - interval '1 day' WHERE public_id = ?::uuid", older);
        postWithPlace(stranger, "PUBLIC", place("부산", "CAFE", 129.07, 35.18, "PUBLIC"));

        String body = inBounds(me, BBOX).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(JsonPath.<List<String>>read(body, "$[*].place.name")).containsExactly("같은 장소");
        assertThat(JsonPath.<List<String>>read(body, "$[0].postIds")).containsExactly(newer, older);
        assertThat(JsonPath.<Integer>read(body, "$[0].postCount")).isEqualTo(2);
    }

    @Test
    @DisplayName("카테고리를 주면 그 카테고리만")
    void category() throws Exception {
        postWithPlace(stranger, "PUBLIC", place("카페", "CAFE", 127.0525, 37.5446, "PUBLIC"));
        postWithPlace(stranger, "PUBLIC", place("공원", "PARK", 127.0526, 37.5446, "PUBLIC"));

        assertThat(placeNames(mvc.perform(as(me, get("/api/v1/feeds/places/in-bounds").param("bbox", BBOX).param("category", "PARK")))))
                .containsExactly("공원");
    }

    @Test
    @DisplayName("bbox가 없거나 형식이 틀리면 400 INVALID_INPUT, 한 변이 16km를 넘으면 400 BOUNDS_TOO_LARGE, 비로그인은 401")
    void invalidRequests() throws Exception {
        for (String bad : new String[] {"", "127.0,37.5,127.1", "a,b,c,d", "127.1,37.5,127.0,37.6", "NaN,37.5,127.1,37.6"}) {
            inBounds(me, bad).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                    .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
        }
        mvc.perform(as(me, get("/api/v1/feeds/places/in-bounds")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
        inBounds(me, "126.0,37.0,128.0,38.0").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("BOUNDS_TOO_LARGE"));
        mvc.perform(get("/api/v1/feeds/places/in-bounds").servletPath("/api/v1").param("bbox", BBOX))
                .andExpect(status().isUnauthorized());
    }

    private ResultActions inBounds(long userId, String bbox) throws Exception {
        return mvc.perform(as(userId, get("/api/v1/feeds/places/in-bounds").param("bbox", bbox)));
    }

    private static List<String> placeNames(ResultActions result) throws Exception {
        String body = result.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$[*].place.name");
    }

    private long user() {
        String username = "m" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        long id = jdbc.queryForObject("INSERT INTO users (username, email) VALUES (?, ?) RETURNING id",
                Long.class, username, username + "@example.com");
        jdbc.update("""
                INSERT INTO user_terms_agreements (user_id, terms_id, agreed_at)
                SELECT ?, id, now() FROM terms WHERE is_required = TRUE
                """, id);
        return id;
    }

    private long place(String name, String category, double lng, double lat, String visibility) {
        return jdbc.queryForObject("""
                INSERT INTO places (source_type, name, location, category, visibility)
                VALUES ('SYSTEM', ?, ST_SetSRID(ST_MakePoint(?, ?), 4326)::geography, ?, ?)
                RETURNING id
                """, Long.class, name, lng, lat, category, visibility);
    }

    /** @return 게시물 공개 id */
    private String postWithPlace(long author, String visibility, long placeId) {
        long feed = jdbc.queryForObject("INSERT INTO feeds (user_id, content, visibility) VALUES (?, '본문', ?) RETURNING id",
                Long.class, author, visibility);
        jdbc.update("INSERT INTO feed_places (feed_id, place_id) VALUES (?, ?)", feed, placeId);
        return jdbc.queryForObject("SELECT public_id::text FROM feeds WHERE id = ?", String.class, feed);
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder as(
            long userId, org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder builder) {
        return builder.servletPath("/api/v1").with(authentication(UsernamePasswordAuthenticationToken.authenticated(
                new LoginUser(userId), null, List.of(new SimpleGrantedAuthority("ROLE_USER")))));
    }
}
