package com.pickong.notification.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.pickong.TestcontainersConfiguration;
import com.pickong.common.security.LoginUser;
import com.pickong.feed.FeedTestIds;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

/**
 * 알림 HTTP API (#319): 실제 보안 필터 · 마이그레이션(V47) · 조회 SQL을 함께 확인합니다. 테스트마다 롤백합니다.
 * 알림은 이벤트로만 만들어지므로 여기서는 JDBC로 직접 넣습니다 (이벤트 흐름은 NotificationEventIntegrationTest).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class NotificationIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    private long me;
    private long jimin;
    private String jiminName;
    private long minsu;

    @BeforeEach
    void setUp() {
        me = insertUser(randomUsername(), null);
        jiminName = randomUsername();
        jimin = insertUser(jiminName, "지민");
        minsu = insertUser(randomUsername(), null);
    }

    @Test
    @DisplayName("목록: 최근 순, 종류별 대상(게시물 공개 id · 댓글 id · 댓글 첫 줄)과 한 사람(이름 없으면 아이디)을 실어 줌")
    void listShape() throws Exception {
        long feed = insertFeed(me, "PUBLIC");
        long comment = insertComment(feed, jimin, null, "첫 줄\n둘째 줄");
        long follow = insertNotification(me, "FOLLOW", minsu, null, null);
        long like = insertNotification(me, "FEED_LIKE", jimin, "FEED", feed);
        long commented = insertNotification(me, "COMMENT", jimin, "COMMENT", comment);

        list(me, "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id").value(contains(id(commented), id(like), id(follow))))
                .andExpect(jsonPath("$.nextCursor").value(nullValue()))
                .andExpect(jsonPath("$.items[0].type").value("COMMENT"))
                .andExpect(jsonPath("$.items[0].actor.username").value(jiminName))
                .andExpect(jsonPath("$.items[0].actor.nickname").value("지민"))
                .andExpect(jsonPath("$.items[0].postId").value(FeedTestIds.publicId(jdbc, feed)))
                .andExpect(jsonPath("$.items[0].commentId").value(String.valueOf(comment)))
                .andExpect(jsonPath("$.items[0].commentText").value("첫 줄"))
                .andExpect(jsonPath("$.items[0].postHasPhoto").value(false))
                .andExpect(jsonPath("$.items[0].read").value(false))
                .andExpect(jsonPath("$.items[1].type").value("FEED_LIKE"))
                .andExpect(jsonPath("$.items[1].postId").value(FeedTestIds.publicId(jdbc, feed)))
                .andExpect(jsonPath("$.items[1].commentId").value(nullValue()))
                .andExpect(jsonPath("$.items[2].type").value("FOLLOW"))
                .andExpect(jsonPath("$.items[2].postId").value(nullValue()))
                .andExpect(jsonPath("$.items[2].actor.nickname").value(usernameOf(minsu)));
    }

    @Test
    @DisplayName("일정 알림: 한 사람 없이 일정(공개 id · 제목 · 날짜)을 실어 주고, 일정을 지우면 목록 · 안 읽은 수에서 빠짐 (#479)")
    void planReminder() throws Exception {
        long plan = jdbc.queryForObject(
                "INSERT INTO plans (user_id, title, plan_date) VALUES (?, '성수 나들이', DATE '2026-12-08') RETURNING id",
                Long.class, me);
        String planPublicId = jdbc.queryForObject("SELECT public_id::text FROM plans WHERE id = ?", String.class, plan);
        long reminder = insertNotification(me, "PLAN_REMINDER", null, "PLAN", plan);

        list(me, "")
                .andExpect(jsonPath("$.items[*].id").value(contains(id(reminder))))
                .andExpect(jsonPath("$.items[0].type").value("PLAN_REMINDER"))
                .andExpect(jsonPath("$.items[0].actor").value(nullValue()))
                .andExpect(jsonPath("$.items[0].postId").value(nullValue()))
                .andExpect(jsonPath("$.items[0].plan.id").value(planPublicId))
                .andExpect(jsonPath("$.items[0].plan.title").value("성수 나들이"))
                .andExpect(jsonPath("$.items[0].plan.date").value("2026-12-08"));
        unreadCount(me).andExpect(jsonPath("$.count").value(1));

        jdbc.update("DELETE FROM plans WHERE id = ?", plan);

        list(me, "").andExpect(jsonPath("$.items", hasSize(0)));
        unreadCount(me).andExpect(jsonPath("$.count").value(0));
    }

    // 제약 위반은 트랜잭션을 중단시키므로 테스트 하나에 한 번만 확인합니다 (ck_notifications_actor)
    @Test
    @DisplayName("일정 알림에는 한 사람을 넣을 수 없음")
    void planReminderHasNoActor() {
        long plan = jdbc.queryForObject(
                "INSERT INTO plans (user_id, title, plan_date) VALUES (?, '일정', DATE '2026-12-08') RETURNING id", Long.class, me);
        assertThatThrownBy(() -> insertNotification(me, "PLAN_REMINDER", jimin, "PLAN", plan))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("일정 알림이 아니면 한 사람이 있어야 함")
    void otherTypesNeedActor() {
        assertThatThrownBy(() -> insertNotification(me, "FOLLOW", null, null, null))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("목록: 커서로 이어서, 남의 알림은 섞이지 않음")
    void listCursor() throws Exception {
        long first = insertNotification(me, "FOLLOW", jimin, null, null);
        long second = insertNotification(me, "FOLLOW", minsu, null, null);
        insertNotification(jimin, "FOLLOW", minsu, null, null);

        String body = list(me, "?size=1")
                .andExpect(jsonPath("$.items[*].id").value(contains(id(second))))
                .andExpect(jsonPath("$.nextCursor").value(id(second)))
                .andReturn().getResponse().getContentAsString();
        String cursor = JsonPath.read(body, "$.nextCursor");
        list(me, "?size=1&cursor=" + cursor)
                .andExpect(jsonPath("$.items[*].id").value(contains(id(first))))
                .andExpect(jsonPath("$.nextCursor").value(nullValue()));
    }

    @Test
    @DisplayName("목록 · 안 읽은 수: 차단 사이 · 정상이 아닌 회원 · 지운/숨긴 대상 · 더는 볼 수 없는 게시물의 알림은 빠짐")
    void hiddenNotifications() throws Exception {
        long other = insertUser(randomUsername(), null);
        long blocked = insertUser(randomUsername(), null);
        long suspended = insertUser(randomUsername(), null);
        long myFeed = insertFeed(me, "PUBLIC");
        long hiddenFeed = insertFeed(me, "PUBLIC");
        long deletedComment = insertComment(myFeed, jimin, null, "지운 댓글");
        long followersFeed = insertFeed(other, "FOLLOWERS");
        long myCommentThere = insertComment(followersFeed, me, null, "내 댓글");
        long visible = insertNotification(me, "FOLLOW", jimin, null, null);

        jdbc.update("INSERT INTO user_blocks (blocker_id, blocked_id) VALUES (?, ?)", blocked, me);
        insertNotification(me, "FOLLOW", blocked, null, null);
        jdbc.update("UPDATE users SET status = 'SUSPENDED' WHERE id = ?", suspended);
        insertNotification(me, "FOLLOW", suspended, null, null);
        jdbc.update("UPDATE feeds SET hidden_at = now() WHERE id = ?", hiddenFeed);
        insertNotification(me, "FEED_LIKE", jimin, "FEED", hiddenFeed);
        jdbc.update("UPDATE comments SET deleted_at = now() WHERE id = ?", deletedComment);
        insertNotification(me, "COMMENT", jimin, "COMMENT", deletedComment);
        // 팔로워 공개 글에 단 내 댓글의 좋아요: 작성자를 팔로우하지 않으면 볼 수 없는 글이라 빠짐
        insertNotification(me, "COMMENT_LIKE", minsu, "COMMENT", myCommentThere);

        list(me, "").andExpect(jsonPath("$.items[*].id").value(contains(id(visible))));
        unreadCount(me).andExpect(jsonPath("$.count").value(1));

        // 팔로우하면 다시 보임
        jdbc.update("INSERT INTO follows (follower_id, followee_id) VALUES (?, ?)", me, other);
        list(me, "").andExpect(jsonPath("$.items", hasSize(2)));
        unreadCount(me).andExpect(jsonPath("$.count").value(2));
    }

    @Test
    @DisplayName("읽음: 하나 읽으면 안 읽은 수가 줄고, 다시 읽어도 204, 남의 알림 · 없는 알림은 404")
    void markRead() throws Exception {
        long mine = insertNotification(me, "FOLLOW", jimin, null, null);
        insertNotification(me, "FOLLOW", minsu, null, null);
        long others = insertNotification(jimin, "FOLLOW", minsu, null, null);
        unreadCount(me).andExpect(jsonPath("$.count").value(2));

        read(me, mine).andExpect(status().isNoContent());
        read(me, mine).andExpect(status().isNoContent());
        unreadCount(me).andExpect(jsonPath("$.count").value(1));
        list(me, "").andExpect(jsonPath("$.items[1].read").value(true));

        read(me, others)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOTIFICATION_NOT_FOUND"));
        read(me, 999_999_999L).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT is_read FROM notifications WHERE id = ?", Boolean.class, others)).isFalse();
    }

    @Test
    @DisplayName("전체 읽음: 내 알림만 모두 읽음")
    void markAllRead() throws Exception {
        insertNotification(me, "FOLLOW", jimin, null, null);
        insertNotification(me, "FOLLOW", minsu, null, null);
        insertNotification(jimin, "FOLLOW", minsu, null, null);

        mvc.perform(post("/api/v1/notifications/read-all").servletPath("/api/v1")
                        .with(authentication(member(me))).with(csrf()))
                .andExpect(status().isNoContent());

        unreadCount(me).andExpect(jsonPath("$.count").value(0));
        unreadCount(jimin).andExpect(jsonPath("$.count").value(1));
    }

    @Test
    @DisplayName("로그인 없이 401, cursor · size를 빼도 목록은 조회되고, 잘못된 값은 400")
    void validation() throws Exception {
        mvc.perform(get("/api/v1/notifications").servletPath("/api/v1"))
                .andExpect(status().isUnauthorized());
        list(me, "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray());
        list(me, "?size=0")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("size는 1 이상이어야 합니다"));
        list(me, "?size=51")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("size는 50 이하이어야 합니다"));
        list(me, "?cursor=0")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("cursor를 확인해 주세요."));
        list(me, "?cursor=abc")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
        list(me, "?size=x")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
        mvc.perform(patch("/api/v1/notifications/abc/read").servletPath("/api/v1")
                        .with(authentication(member(me))).with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
    }

    @Test
    @DisplayName("같은 팔로우 · 좋아요 알림은 하나만 (V47 ux_notifications_once), 댓글은 여러 개")
    void uniqueOnce() {
        long feed = insertFeed(me, "PUBLIC");
        String insert = """
                INSERT INTO notifications (user_id, type, actor_id, target_type, target_id) VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (user_id, type, actor_id, target_type, target_id)
                    WHERE type IN ('FOLLOW', 'FEED_LIKE', 'COMMENT_LIKE') DO NOTHING
                """;
        assertThat(jdbc.update(insert, me, "FOLLOW", jimin, null, null)).isEqualTo(1);
        assertThat(jdbc.update(insert, me, "FOLLOW", jimin, null, null)).isZero();
        assertThat(jdbc.update(insert, me, "FEED_LIKE", jimin, "FEED", feed)).isEqualTo(1);
        assertThat(jdbc.update(insert, me, "FEED_LIKE", jimin, "FEED", feed)).isZero();
        long comment = insertComment(feed, jimin, null, "댓글");
        assertThat(jdbc.update(insert, me, "COMMENT", jimin, "COMMENT", comment)).isEqualTo(1);
        assertThat(jdbc.update(insert, me, "COMMENT", jimin, "COMMENT", comment)).isEqualTo(1);
    }

    // ---- 요청 ----

    private ResultActions list(long userId, String query) throws Exception {
        return mvc.perform(get("/api/v1/notifications" + query).servletPath("/api/v1")
                .with(authentication(member(userId))));
    }

    private ResultActions unreadCount(long userId) throws Exception {
        return mvc.perform(get("/api/v1/notifications/unread-count").servletPath("/api/v1")
                .with(authentication(member(userId))));
    }

    private ResultActions read(long userId, long notificationId) throws Exception {
        return mvc.perform(patch("/api/v1/notifications/" + notificationId + "/read").servletPath("/api/v1")
                .with(authentication(member(userId))).with(csrf()));
    }

    // ---- 데이터 ----

    private static String id(long id) {
        return String.valueOf(id);
    }

    private static String randomUsername() {
        return "n" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    private long insertUser(String username, String displayName) {
        long id = jdbc.queryForObject("INSERT INTO users (username, email, display_name) VALUES (?, ?, ?) RETURNING id",
                Long.class, username, username + "@example.com", displayName);
        // 필수 약관 재동의 필터에 걸리지 않도록 동의해 둡니다.
        jdbc.update("""
                INSERT INTO user_terms_agreements (user_id, terms_id, agreed_at)
                SELECT ?, id, now() FROM terms WHERE is_required = TRUE
                """, id);
        return id;
    }

    private String usernameOf(long userId) {
        return jdbc.queryForObject("SELECT username FROM users WHERE id = ?", String.class, userId);
    }

    private long insertFeed(long authorId, String visibility) {
        return jdbc.queryForObject("INSERT INTO feeds (user_id, content, visibility) VALUES (?, '게시물', ?) RETURNING id",
                Long.class, authorId, visibility);
    }

    private long insertComment(long feedId, long authorId, Long parentId, String content) {
        return jdbc.queryForObject(
                "INSERT INTO comments (feed_id, user_id, content, parent_id) VALUES (?, ?, ?, ?) RETURNING id",
                Long.class, feedId, authorId, content, parentId);
    }

    private long insertNotification(long userId, String type, Long actorId, String targetType, Long targetId) {
        return jdbc.queryForObject("""
                INSERT INTO notifications (user_id, type, actor_id, target_type, target_id)
                VALUES (?, ?, ?, ?, ?) RETURNING id
                """, Long.class, userId, type, actorId, targetType, targetId);
    }

    private static UsernamePasswordAuthenticationToken member(long userId) {
        return UsernamePasswordAuthenticationToken.authenticated(
                new LoginUser(userId), null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
    }
}
