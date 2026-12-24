package com.pickong.conversation.adapter.in.websocket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pickong.feed.FeedTestIds;
import com.pickong.TestcontainersConfiguration;
import com.pickong.auth.adapter.in.security.AuthCookies;
import com.pickong.auth.application.port.out.TokenIssuerPort;
import com.pickong.conversation.application.port.in.ConversationCommandUseCase;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.converter.JacksonJsonMessageConverter;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

/**
 * 실제 서버에 STOMP로 붙어 보내기 · 받기 · 오류 · 읽음을 확인합니다 (common 5.9). REDIS_HOST가 없어 서버 안 전달로 동작합니다.
 * 서버가 다른 스레드 · 트랜잭션에서 읽어야 해서 롤백하지 않고, 만든 회원을 지워 정리합니다(대화 · 메시지는 CASCADE).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class DmStompIntegrationTest {

    private static final String FRONTEND_ORIGIN = "http://localhost:3000";
    private static final long WAIT_SECONDS = 5;

    @LocalServerPort
    int port;

    @Autowired
    JdbcTemplate jdbc;

    /** Access Token만 발급합니다 (refresh_tokens 행을 만들지 않아 회원을 지울 수 있음). */
    @Autowired
    TokenIssuerPort tokens;

    @Autowired
    ConversationCommandUseCase conversations;

    private WebSocketStompClient client;
    private final List<Long> users = new ArrayList<>();
    private final List<Long> places = new ArrayList<>();
    private final List<Long> feeds = new ArrayList<>();
    private final List<StompSession> sessions = new ArrayList<>();

    private long a;
    private long b;
    private String bName;
    private long conversation;

    @BeforeEach
    void setUp() {
        client = new WebSocketStompClient(new StandardWebSocketClient());
        client.setMessageConverter(new JacksonJsonMessageConverter());
        a = insertUser(randomUsername());
        bName = randomUsername();
        b = insertUser(bName);
        conversation = conversations.openDirect(a, bName).conversation().id();
    }

    @AfterEach
    void tearDown() {
        sessions.forEach(s -> {
            if (!s.isConnected()) {
                return;
            }
            try {
                s.disconnect();
            } catch (RuntimeException ex) {
                // 금지 목적지로 서버가 먼저 끊으면, 아직 연결로 보여도 여기서 다시 끊다가 실패함
            }
        });
        client.stop();
        // 장소는 주인(회원)보다 먼저 지움. 장소를 붙인 메시지는 SET NULL이라 막지 않음
        places.forEach(id -> jdbc.update("DELETE FROM places WHERE id = ?", id));
        // 게시물은 작성자보다 먼저, 게시물 사진 연결(feed_photos, CASCADE)은 사진 기록보다 먼저 지움
        feeds.forEach(id -> jdbc.update("DELETE FROM feeds WHERE id = ?", id));
        users.forEach(id -> {
            // 사진을 붙인 메시지가 사진 기록을 RESTRICT로 붙잡고 있어 메시지 → 사진 순서로 지웁니다
            jdbc.update("DELETE FROM messages WHERE sender_id = ?", id);
            jdbc.update("DELETE FROM media_files WHERE user_id = ?", id);
            jdbc.update("DELETE FROM user_terms_agreements WHERE user_id = ?", id);
            jdbc.update("DELETE FROM users WHERE id = ?", id);
        });
    }

    @Test
    @DisplayName("보내기: 저장하고, 상대는 isMine=false · 나는 isMine=true(전송 확인, clientMessageId 포함)로 받는다")
    void sendDelivers() throws Exception {
        Client me = connect(a);
        Client partner = connect(b);
        String clientMessageId = UUID.randomUUID().toString();

        me.session.send("/app/dm.send", sendBody(conversation, clientMessageId, "안녕"));

        Map<String, Object> received = partner.nextEvent();
        assertThat(received.get("type")).isEqualTo("MESSAGE_CREATED");
        Map<String, Object> data = data(received);
        assertThat(data.get("conversationId")).isEqualTo(String.valueOf(conversation));
        assertThat(data.get("senderId")).isEqualTo(publicIdOf(a));
        assertThat(data.get("isMine")).isEqualTo(false);
        assertThat(data.get("text")).isEqualTo("안녕");
        assertThat(data.get("attachment")).isNull();
        assertThat(data.get("clientMessageId")).isEqualTo(clientMessageId);
        assertThat(data.get("createdAt")).isInstanceOf(String.class);

        Map<String, Object> mine = data(me.nextEvent());
        assertThat(mine.get("isMine")).isEqualTo(true);
        assertThat(mine.get("id")).isEqualTo(data.get("id"));
        assertThat(mine.get("clientMessageId")).isEqualTo(clientMessageId);

        assertThat(countMessages()).isEqualTo(1);
        // 보낸 사람은 자기 메시지까지 읽은 상태
        assertThat(jdbc.queryForObject("SELECT last_read_message_id FROM conversation_members WHERE conversation_id = ? AND user_id = ?",
                Long.class, conversation, a)).isEqualTo(Long.parseLong((String) data.get("id")));
    }

    @Test
    @DisplayName("같은 clientMessageId로 다시 보내면 저장하지 않고 보낸 사람에게만 같은 메시지로 다시 확인")
    void duplicateIsNotStoredTwice() throws Exception {
        Client me = connect(a);
        Client partner = connect(b);
        String clientMessageId = UUID.randomUUID().toString();

        me.session.send("/app/dm.send", sendBody(conversation, clientMessageId, "한 번만"));
        String firstId = (String) data(partner.nextEvent()).get("id");
        me.drainEvents();

        me.session.send("/app/dm.send", sendBody(conversation, clientMessageId, "한 번만"));

        assertThat(data(me.nextEvent()).get("id")).isEqualTo(firstId);
        assertThat(partner.events.poll(500, TimeUnit.MILLISECONDS)).isNull();
        assertThat(countMessages()).isEqualTo(1);
    }

    @Test
    @DisplayName("업무 오류는 /user/queue/errors로, HTTP와 같은 status · code · message에 clientMessageId를 담는다. 연결은 유지")
    void businessErrors() throws Exception {
        long other = insertUser(randomUsername());
        long notMine = conversations.openDirect(b, usernameOf(other)).conversation().id();
        Client me = connect(a);
        String clientMessageId = UUID.randomUUID().toString();

        me.session.send("/app/dm.send", sendBody(notMine, clientMessageId, "몰래"));
        Map<String, Object> error = me.nextError();
        assertThat(error).containsEntry("status", 404).containsEntry("code", "CONVERSATION_NOT_FOUND")
                .containsEntry("clientMessageId", clientMessageId);
        assertThat(error.get("message")).isEqualTo("대화를 찾을 수 없습니다.");

        me.session.send("/app/dm.send", sendBody(conversation, UUID.randomUUID().toString(), "   "));
        assertThat(me.nextError()).containsEntry("code", "EMPTY_MESSAGE");

        Map<String, Object> unknown = sendBody(conversation, UUID.randomUUID().toString(), "모름");
        unknown.put("attachment", Map.of("type", "COLLECTION", "collectionId", "1"));
        me.session.send("/app/dm.send", unknown);
        assertThat(me.nextError()).containsEntry("code", "ATTACHMENT_NOT_SUPPORTED");

        Map<String, Object> badPostId = sendBody(conversation, UUID.randomUUID().toString(), "게시물");
        badPostId.put("attachment", Map.of("type", "POST", "postId", "abc"));
        me.session.send("/app/dm.send", badPostId);
        assertThat(me.nextError()).containsEntry("code", "INVALID_INPUT");

        Map<String, Object> badPlaceId = sendBody(conversation, UUID.randomUUID().toString(), "장소");
        badPlaceId.put("attachment", Map.of("type", "PLACE", "placeId", "p1"));
        me.session.send("/app/dm.send", badPlaceId);
        assertThat(me.nextError()).containsEntry("code", "INVALID_INPUT");

        Map<String, Object> noMediaId = sendBody(conversation, UUID.randomUUID().toString(), "사진");
        noMediaId.put("attachment", Map.of("type", "IMAGE", "url", "https://img"));
        me.session.send("/app/dm.send", noMediaId);
        assertThat(me.nextError()).containsEntry("code", "INVALID_INPUT");

        me.session.send("/app/dm.send", imageBody(conversation, UUID.randomUUID().toString(), null, 999_999_999L));
        assertThat(me.nextError()).containsEntry("status", 404).containsEntry("code", "MEDIA_NOT_FOUND");

        me.session.send("/app/dm.send", sendBody(conversation, "not-a-uuid", "안녕"));
        assertThat(me.nextError()).containsEntry("code", "INVALID_INPUT").containsEntry("clientMessageId", "not-a-uuid");

        assertThat(me.session.isConnected()).isTrue();
        assertThat(countMessages()).isZero();
    }

    @Test
    @DisplayName("사진: 글 없이 보내면 본문 없이 저장되고, 모두 같은 고정 주소(/api/v1/…/image)의 사진 첨부로 받는다")
    void sendImage() throws Exception {
        long media = insertMedia(a, "MESSAGE");
        Client me = connect(a);
        Client partner = connect(b);
        String clientMessageId = UUID.randomUUID().toString();

        me.session.send("/app/dm.send", imageBody(conversation, clientMessageId, "", media));

        Map<String, Object> data = data(partner.nextEvent());
        String id = (String) data.get("id");
        assertThat(data.get("text")).isNull();
        assertThat(data.get("attachment")).isEqualTo(Map.of("type", "IMAGE",
                "url", "/api/v1/conversations/" + conversation + "/messages/" + id + "/image"));
        assertThat(data(me.nextEvent()).get("attachment")).isEqualTo(data.get("attachment"));
        assertThat(jdbc.queryForObject("SELECT attachment_media_id FROM messages WHERE id = ?", Long.class, Long.parseLong(id)))
                .isEqualTo(media);
        me.drainEvents();

        // 같은 clientMessageId로 다시 보내면 사진 확인 없이 같은 메시지로 다시 확인
        me.session.send("/app/dm.send", imageBody(conversation, clientMessageId, "", media));
        assertThat(data(me.nextEvent()).get("id")).isEqualTo(id);
        me.drainEvents();

        // 새 메시지에 같은 사진을 쓰면 409
        String again = UUID.randomUUID().toString();
        me.session.send("/app/dm.send", imageBody(conversation, again, "또", media));
        assertThat(me.nextError()).containsEntry("status", 409).containsEntry("code", "MESSAGE_IMAGE_IN_USE")
                .containsEntry("clientMessageId", again);
        assertThat(countMessages()).isEqualTo(1);
    }

    @Test
    @DisplayName("사진 확인: 게시물용 사진 400 MEDIA_PURPOSE_MISMATCH, 남의 사진 404 MEDIA_NOT_FOUND, 저장 없음")
    void imageRules() throws Exception {
        long feedPhoto = insertMedia(a, "FEED");
        long partnersPhoto = insertMedia(b, "MESSAGE");
        Client me = connect(a);

        me.session.send("/app/dm.send", imageBody(conversation, UUID.randomUUID().toString(), "사진", feedPhoto));
        assertThat(me.nextError()).containsEntry("status", 400).containsEntry("code", "MEDIA_PURPOSE_MISMATCH");

        me.session.send("/app/dm.send", imageBody(conversation, UUID.randomUUID().toString(), "사진", partnersPhoto));
        assertThat(me.nextError()).containsEntry("status", 404).containsEntry("code", "MEDIA_NOT_FOUND");

        assertThat(countMessages()).isZero();
    }

    @Test
    @DisplayName("장소: 글과 함께 보내면 둘 다 저장되고, 모두 장소 카드(공개 id · 이름 · 좌표)가 붙은 메시지를 받는다")
    void sendPlace() throws Exception {
        long placeId = insertPlace("PUBLIC", null);
        UUID publicId = placePublicId(placeId);
        Client me = connect(a);
        Client partner = connect(b);

        me.session.send("/app/dm.send", placeBody(conversation, UUID.randomUUID().toString(), "여기 가 보자", publicId));

        Map<String, Object> data = data(partner.nextEvent());
        assertThat(data.get("text")).isEqualTo("여기 가 보자");
        @SuppressWarnings("unchecked")
        Map<String, Object> attachment = (Map<String, Object>) data.get("attachment");
        assertThat(attachment).containsEntry("type", "PLACE");
        @SuppressWarnings("unchecked")
        Map<String, Object> place = (Map<String, Object>) attachment.get("place");
        assertThat(place).containsEntry("id", publicId.toString()).containsEntry("name", "채팅 카페")
                .containsEntry("category", "CAFE").containsEntry("isCustom", false).containsEntry("lat", 37.5)
                .containsEntry("lng", 127.0);
        assertThat(data(me.nextEvent()).get("attachment")).isEqualTo(attachment);
        String id = (String) data.get("id");
        assertThat(jdbc.queryForObject("SELECT attachment_place_id FROM messages WHERE id = ?", Long.class, Long.parseLong(id)))
                .isEqualTo(placeId);
    }

    @Test
    @DisplayName("장소 확인: 없는 장소 · 지운 장소 · 비공개 장소(내 것이어도)는 404 PLACE_NOT_FOUND, 저장 없음")
    void placeRules() throws Exception {
        long deleted = insertPlace("PUBLIC", null);
        jdbc.update("UPDATE places SET deleted_at = now() WHERE id = ?", deleted);
        long mine = insertPlace("PRIVATE", a);
        Client me = connect(a);

        for (UUID place : List.of(UUID.randomUUID(), placePublicId(deleted), placePublicId(mine))) {
            me.session.send("/app/dm.send", placeBody(conversation, UUID.randomUUID().toString(), "여기", place));
            assertThat(me.nextError()).containsEntry("status", 404).containsEntry("code", "PLACE_NOT_FOUND");
        }
        assertThat(countMessages()).isZero();
    }

    @Test
    @DisplayName("게시물: 팔로워 공개 글을 작성자를 팔로우하는 내가 보내면, 나는 게시물 카드 · 팔로우하지 않는 상대는 작성자만 받는다")
    void sendPost() throws Exception {
        String authorName = randomUsername();
        long author = insertUser(authorName);
        long feed = insertFeed(author, "FOLLOWERS", "팔로워에게만\n둘째 줄");
        insertFeedPhoto(feed, author);
        jdbc.update("INSERT INTO follows (follower_id, followee_id) VALUES (?, ?)", a, author);
        Client me = connect(a);
        Client partner = connect(b);

        me.session.send("/app/dm.send", postBody(conversation, UUID.randomUUID().toString(), "이거 봐", feed));

        Map<String, Object> theirs = attachment(data(partner.nextEvent()));
        assertThat(theirs).containsEntry("type", "POST").containsEntry("post", null);
        assertThat(author(theirs)).containsEntry("username", authorName).containsEntry("id", publicIdOf(author));

        Map<String, Object> data = data(me.nextEvent());
        assertThat(data.get("text")).isEqualTo("이거 봐");
        Map<String, Object> mine = attachment(data);
        assertThat(author(mine)).containsEntry("username", authorName);
        @SuppressWarnings("unchecked")
        Map<String, Object> post = (Map<String, Object>) mine.get("post");
        // 카드 id는 게시물 공개 id (#200). 사진은 비공개 저장소라 대표 사진 주소(302 → 서명 주소, #231)
        String publicId = FeedTestIds.publicId(jdbc, feed);
        assertThat(post).containsEntry("id", publicId).containsEntry("imageUrl", "/api/v1/feeds/" + publicId + "/cover")
                .containsEntry("excerpt", "팔로워에게만");
        assertThat(jdbc.queryForObject("SELECT attachment_feed_id FROM messages WHERE id = ?", Long.class,
                Long.parseLong((String) data.get("id")))).isEqualTo(feed);
    }

    @Test
    @DisplayName("게시물 차단: 작성자와 차단 사이인 상대는 작성자 · 게시물 모두 null로 받고, 보낸 나는 카드를 받는다 (양방향)")
    void sendPostBlocked() throws Exception {
        String authorName = randomUsername();
        long author = insertUser(authorName);
        long feed = insertFeed(author, "PUBLIC", "전체 공개");
        Client me = connect(a);
        Client partner = connect(b);

        // 작성자가 상대를 차단
        jdbc.update("INSERT INTO user_blocks (blocker_id, blocked_id) VALUES (?, ?)", author, b);
        me.session.send("/app/dm.send", postBody(conversation, UUID.randomUUID().toString(), "", feed));
        assertThat(attachment(data(partner.nextEvent()))).containsEntry("author", null).containsEntry("post", null);
        assertThat(author(attachment(data(me.nextEvent())))).containsEntry("username", authorName);

        // 상대가 작성자를 차단
        jdbc.update("DELETE FROM user_blocks WHERE blocker_id = ?", author);
        jdbc.update("INSERT INTO user_blocks (blocker_id, blocked_id) VALUES (?, ?)", b, author);
        me.session.send("/app/dm.send", postBody(conversation, UUID.randomUUID().toString(), "", feed));
        assertThat(attachment(data(partner.nextEvent()))).containsEntry("author", null).containsEntry("post", null);
        assertThat(author(attachment(data(me.nextEvent())))).containsEntry("username", authorName);
    }

    @Test
    @DisplayName("1:1 차단: 내가 차단했으면 409 CANNOT_CHAT_BLOCKED. 상대가 나를 차단했으면 보내기는 되지만 나에게만 전달되고 상대에게 숨김")
    void sendBlocked() throws Exception {
        Client me = connect(a);
        Client partner = connect(b);

        // a가 b를 차단: a는 보내지 못함
        jdbc.update("INSERT INTO user_blocks (blocker_id, blocked_id) VALUES (?, ?)", a, b);
        me.session.send("/app/dm.send", sendBody(conversation, UUID.randomUUID().toString(), "안녕"));
        assertThat(me.nextError()).containsEntry("status", 409).containsEntry("code", "CANNOT_CHAT_BLOCKED");
        assertThat(countMessages()).isZero();

        // 차단당한 b가 보내면 b에게는 평소처럼 확인이 오고, 차단한 a에게는 아무것도 가지 않음
        String clientMessageId = UUID.randomUUID().toString();
        partner.session.send("/app/dm.send", sendBody(conversation, clientMessageId, "보이니?"));
        Map<String, Object> mine = data(partner.nextEvent());
        assertThat(mine).containsEntry("text", "보이니?").containsEntry("isMine", true)
                .containsEntry("clientMessageId", clientMessageId);
        assertThat(partner.errors.poll(300, TimeUnit.MILLISECONDS)).isNull();
        assertThat(me.events.poll(500, TimeUnit.MILLISECONDS)).isNull();
        assertThat(jdbc.queryForList("SELECT user_id FROM message_hidden_users WHERE message_id = ?", Long.class,
                Long.parseLong((String) mine.get("id")))).containsExactly(a);

        // 차단을 풀면 다시 주고받음 (차단 중에 보낸 메시지는 계속 숨김, HTTP 테스트에서 확인)
        jdbc.update("DELETE FROM user_blocks WHERE blocker_id = ?", a);
        partner.drainEvents();
        me.session.send("/app/dm.send", sendBody(conversation, UUID.randomUUID().toString(), "다시"));
        assertThat(data(partner.nextEvent())).containsEntry("text", "다시");
    }

    @Test
    @DisplayName("그룹 차단: 차단 사이인 두 사람의 글은 서로에게 전달되지 않고 숨겨지며, 다른 참여자는 모두 받는다")
    void groupBlocked() throws Exception {
        String cName = randomUsername();
        long c = insertUser(cName);
        long group = conversations.createGroup(a, "모임", List.of(bName, cName)).id();
        jdbc.update("INSERT INTO user_blocks (blocker_id, blocked_id) VALUES (?, ?)", a, b);
        Client me = connect(a);
        Client blocked = connect(b);
        Client third = connect(c);

        blocked.session.send("/app/dm.send", sendBody(group, UUID.randomUUID().toString(), "b의 글"));
        String fromB = (String) data(blocked.nextEvent()).get("id");
        assertThat(data(third.nextEvent())).containsEntry("text", "b의 글");
        me.session.send("/app/dm.send", sendBody(group, UUID.randomUUID().toString(), "a의 글"));
        String fromA = (String) data(me.nextEvent()).get("id");
        assertThat(data(third.nextEvent())).containsEntry("text", "a의 글");

        // 같은 서버에서는 내 전송 확인이 한 번 더 올 수 있어(drainEvents 참고), 받은 것 중에 상대 글이 없는지만 봄
        assertThat(textsWithin(me, 500)).doesNotContain("b의 글");
        assertThat(textsWithin(blocked, 100)).doesNotContain("a의 글");
        assertThat(jdbc.queryForList("SELECT user_id FROM message_hidden_users WHERE message_id = ?", Long.class,
                Long.parseLong(fromB))).containsExactly(a);
        assertThat(jdbc.queryForList("SELECT user_id FROM message_hidden_users WHERE message_id = ?", Long.class,
                Long.parseLong(fromA))).containsExactly(b);
        jdbc.update("DELETE FROM conversation_members WHERE conversation_id = ?", group);
        jdbc.update("DELETE FROM messages WHERE conversation_id = ?", group);
        jdbc.update("DELETE FROM conversations WHERE id = ?", group);
    }

    @Test
    @DisplayName("게시물 확인: 없는 게시물 · 남의 나만 보기 · 팔로우하지 않은 사람의 팔로워 공개 · 지운 게시물은 404 POST_NOT_FOUND")
    void postRules() throws Exception {
        long author = insertUser(randomUsername());
        long privateFeed = insertFeed(author, "PRIVATE", "나만");
        long followersFeed = insertFeed(author, "FOLLOWERS", "팔로워만");
        long deletedFeed = insertFeed(author, "PUBLIC", "지움");
        jdbc.update("UPDATE feeds SET deleted_at = now() WHERE id = ?", deletedFeed);
        Client me = connect(a);

        // 없는 게시물은 아무 공개 id(UUID), 나머지는 실제 게시물의 공개 id (#200)
        List<String> postIds = List.of(UUID.randomUUID().toString(), FeedTestIds.publicId(jdbc, privateFeed),
                FeedTestIds.publicId(jdbc, followersFeed), FeedTestIds.publicId(jdbc, deletedFeed));
        for (String postId : postIds) {
            me.session.send("/app/dm.send", postBodyWithId(conversation, UUID.randomUUID().toString(), "봐", postId));
            assertThat(me.nextError()).containsEntry("status", 404).containsEntry("code", "POST_NOT_FOUND");
        }
        assertThat(countMessages()).isZero();
    }

    @Test
    @DisplayName("읽음: 상대와 내 다른 탭이 READ_UPDATED(읽은 회원의 공개 id)를 받는다")
    void readUpdates() throws Exception {
        Client me = connect(a);
        Client partner = connect(b);
        me.session.send("/app/dm.send", sendBody(conversation, UUID.randomUUID().toString(), "읽어 줘"));
        String messageId = (String) data(partner.nextEvent()).get("id");
        me.drainEvents();

        partner.session.send("/app/dm.read", Map.of("conversationId", String.valueOf(conversation), "lastReadMessageId", messageId));

        Map<String, Object> event = me.nextEvent();
        assertThat(event.get("type")).isEqualTo("READ_UPDATED");
        assertThat(data(event)).containsEntry("conversationId", String.valueOf(conversation))
                .containsEntry("userId", publicIdOf(b)).containsEntry("lastReadMessageId", messageId);
        assertThat(partner.nextEvent().get("type")).isEqualTo("READ_UPDATED");
    }

    @Test
    @DisplayName("1:1에서 나간 상대도 새 메시지를 받으면 다시 참여해 대화방이 보인다")
    void leftPartnerRejoinsOnNewMessage() throws Exception {
        conversations.leave(b, conversation);
        Client me = connect(a);
        Client partner = connect(b);

        me.session.send("/app/dm.send", sendBody(conversation, UUID.randomUUID().toString(), "돌아와"));

        assertThat(data(partner.nextEvent()).get("text")).isEqualTo("돌아와");
        assertThat(jdbc.queryForObject("SELECT left_at IS NULL FROM conversation_members WHERE conversation_id = ? AND user_id = ?",
                Boolean.class, conversation, b)).isTrue();
    }

    @Test
    @DisplayName("그룹: 만들기 안내가 모두에게, 글은 보낸 사람 정보와 함께 모두에게, 나가면 남은 사람에게 안내 · 나간 사람에게 CONVERSATION_UPDATED")
    void groupDelivery() throws Exception {
        String cName = randomUsername();
        long c = insertUser(cName);
        Client me = connect(a);
        Client partner = connect(b);
        Client third = connect(c);

        long group = conversations.createGroup(a, "모임", List.of(bName, cName)).id();
        for (Client client : List.of(me, partner, third)) {
            Map<String, Object> created = data(client.nextEvent());
            assertThat(created.get("type")).isEqualTo("SYSTEM");
            assertThat(((Map<?, ?>) created.get("system")).get("event")).isEqualTo("CREATED");
        }

        me.session.send("/app/dm.send", sendBody(group, UUID.randomUUID().toString(), "다들 안녕"));
        for (Client client : List.of(partner, third)) {
            Map<String, Object> text = data(client.nextEvent());
            assertThat(text.get("text")).isEqualTo("다들 안녕");
            assertThat(text.get("isMine")).isEqualTo(false);
            assertThat(((Map<?, ?>) text.get("sender")).get("username")).isEqualTo(usernameOf(a));
        }
        me.drainEvents();

        conversations.leave(c, group);
        for (Client client : List.of(me, partner)) {
            assertThat(((Map<?, ?>) data(client.nextEvent()).get("system")).get("event")).isEqualTo("LEFT");
        }
        Map<String, Object> updated = third.nextEvent();
        assertThat(updated.get("type")).isEqualTo("CONVERSATION_UPDATED");
        assertThat(data(updated).get("conversationId")).isEqualTo(String.valueOf(group));
    }

    @Test
    @DisplayName("허용되지 않은 목적지 구독 · 다른 회원 큐로 직접 보내기는 ERROR(FORBIDDEN_DESTINATION) 후 연결 종료")
    void forbiddenDestinations() throws Exception {
        Client subscriber = connect(a);
        subscriber.session.subscribe("/topic/everything", new MapFrameHandler(new LinkedBlockingQueue<>()));
        assertThat(subscriber.handler.errors.poll(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo("FORBIDDEN_DESTINATION");

        Client sender = connect(a);
        sender.session.send("/user/" + b + "/queue/dm", Map.of("type", "MESSAGE_CREATED"));
        assertThat(sender.handler.errors.poll(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo("FORBIDDEN_DESTINATION");
    }

    @Test
    @DisplayName("핸드셰이크: 쿠키가 없거나 다른 사이트(Origin)에서 오면 연결되지 않는다")
    void handshakeRejected() {
        WebSocketHttpHeaders noCookie = new WebSocketHttpHeaders();
        noCookie.setOrigin(FRONTEND_ORIGIN);
        assertThatThrownBy(() -> client.connectAsync(url(), noCookie, new StompSessionHandlerAdapter() {
        }).get(WAIT_SECONDS, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class);

        WebSocketHttpHeaders otherOrigin = headers(a);
        otherOrigin.setOrigin("https://evil.example");
        assertThatThrownBy(() -> client.connectAsync(url(), otherOrigin, new StompSessionHandlerAdapter() {
        }).get(WAIT_SECONDS, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class);
    }

    // ---- STOMP 클라이언트 ----

    private Client connect(long userId) throws Exception {
        ErrorCapturingHandler handler = new ErrorCapturingHandler();
        StompSession session = client.connectAsync(url(), headers(userId), handler).get(WAIT_SECONDS, TimeUnit.SECONDS);
        sessions.add(session);
        Client c = new Client(session, handler, new LinkedBlockingQueue<>(), new LinkedBlockingQueue<>());
        session.subscribe("/user/queue/dm", new MapFrameHandler(c.events));
        session.subscribe("/user/queue/errors", new MapFrameHandler(c.errors));
        // 한 연결의 프레임은 받은 순서대로 처리되므로(preserveReceiveOrder), 이 오류가 오면 위 구독이 모두 등록된 것입니다.
        session.send("/app/dm.read", Map.of("conversationId", "0"));
        assertThat(c.nextError()).containsEntry("code", "INVALID_INPUT");
        return c;
    }

    private WebSocketHttpHeaders headers(long userId) {
        WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
        headers.add("Cookie", AuthCookies.ACCESS_TOKEN + "=" + tokens.issueAccessToken(userId));
        headers.setOrigin(FRONTEND_ORIGIN);
        return headers;
    }

    private String url() {
        return "ws://localhost:" + port + "/api/v1/ws";
    }

    @SuppressWarnings("unchecked")
    /** 이 시간 동안 받은 메시지 이벤트의 글 */
    private static List<Object> textsWithin(Client client, long millis) throws InterruptedException {
        List<Object> texts = new ArrayList<>();
        Map<String, Object> event;
        while ((event = client.events.poll(millis, TimeUnit.MILLISECONDS)) != null) {
            texts.add(data(event).get("text"));
        }
        return texts;
    }

    private static Map<String, Object> data(Map<String, Object> event) {
        return (Map<String, Object>) event.get("data");
    }

    private static Map<String, Object> sendBody(long conversationId, String clientMessageId, String text) {
        Map<String, Object> body = new HashMap<>();
        body.put("conversationId", String.valueOf(conversationId));
        body.put("clientMessageId", clientMessageId);
        body.put("text", text);
        body.put("attachment", null);
        return body;
    }

    private static Map<String, Object> imageBody(long conversationId, String clientMessageId, String text, long mediaId) {
        Map<String, Object> body = sendBody(conversationId, clientMessageId, text);
        body.put("attachment", Map.of("type", "IMAGE", "mediaId", String.valueOf(mediaId)));
        return body;
    }

    // 게시물은 공개 id로 보냄 (#200). jdbc로 공개 id를 읽어서 static이 아님
    private Map<String, Object> postBody(long conversationId, String clientMessageId, String text, long feedId) {
        return postBodyWithId(conversationId, clientMessageId, text, FeedTestIds.publicId(jdbc, feedId));
    }

    private static Map<String, Object> postBodyWithId(long conversationId, String clientMessageId, String text, String postId) {
        Map<String, Object> body = sendBody(conversationId, clientMessageId, text);
        body.put("attachment", Map.of("type", "POST", "postId", postId));
        return body;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> attachment(Map<String, Object> data) {
        return (Map<String, Object>) data.get("attachment");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> author(Map<String, Object> attachment) {
        return (Map<String, Object>) attachment.get("author");
    }

    /** 게시물. 테스트가 끝나면 지웁니다 */
    private long insertFeed(long authorId, String visibility, String content) {
        long id = jdbc.queryForObject("INSERT INTO feeds (user_id, content, visibility) VALUES (?, ?, ?) RETURNING id",
                Long.class, authorId, content, visibility);
        feeds.add(id);
        return id;
    }

    /** 게시물 사진 (확인이 끝난 공개 사진) */
    private void insertFeedPhoto(long feedId, long authorId) {
        long media = jdbc.queryForObject("""
                INSERT INTO media_files (user_id, status, purpose, storage_key, mime_type, size_bytes)
                VALUES (?, 'UPLOADED', 'FEED', ?, 'image/jpeg', 1024) RETURNING id
                """, Long.class, authorId, "feeds/" + UUID.randomUUID() + ".jpg");
        jdbc.update("INSERT INTO feed_photos (feed_id, media_file_id, sort_order) VALUES (?, ?, 0)", feedId, media);
    }

    private static Map<String, Object> placeBody(long conversationId, String clientMessageId, String text, UUID placeId) {
        Map<String, Object> body = sendBody(conversationId, clientMessageId, text);
        body.put("attachment", Map.of("type", "PLACE", "placeId", placeId.toString()));
        return body;
    }

    /** 장소 (주인이 있으면 직접 등록한 장소). 테스트가 끝나면 지웁니다 */
    private long insertPlace(String visibility, Long ownerId) {
        long id = jdbc.queryForObject("""
                INSERT INTO places (source_type, name, location, category, visibility, owner_id)
                VALUES (?, '채팅 카페', ST_SetSRID(ST_MakePoint(127.0, 37.5), 4326)::geography, 'CAFE', ?, ?)
                RETURNING id
                """, Long.class, ownerId == null ? "SYSTEM" : "CUSTOM", visibility, ownerId);
        places.add(id);
        return id;
    }

    private UUID placePublicId(long placeId) {
        return jdbc.queryForObject("SELECT public_id FROM places WHERE id = ?", UUID.class, placeId);
    }

    /** 업로드 확인까지 끝난 사진 기록 (purpose: FEED · MESSAGE) */
    private long insertMedia(long userId, String purpose) {
        String prefix = "MESSAGE".equals(purpose) ? "messages/" : "feeds/";
        return jdbc.queryForObject("""
                INSERT INTO media_files (user_id, status, purpose, storage_key, mime_type, size_bytes)
                VALUES (?, 'UPLOADED', ?, ?, 'image/webp', 1024) RETURNING id
                """, Long.class, userId, purpose, prefix + UUID.randomUUID() + ".webp");
    }

    private record Client(StompSession session, ErrorCapturingHandler handler,
                          BlockingQueue<Map<String, Object>> events, BlockingQueue<Map<String, Object>> errors) {

        Map<String, Object> nextEvent() throws InterruptedException {
            Map<String, Object> event = events.poll(WAIT_SECONDS, TimeUnit.SECONDS);
            assertThat(event).as("이벤트를 받지 못함").isNotNull();
            return event;
        }

        Map<String, Object> nextError() throws InterruptedException {
            Map<String, Object> error = errors.poll(WAIT_SECONDS, TimeUnit.SECONDS);
            assertThat(error).as("오류를 받지 못함").isNotNull();
            return error;
        }

        /** 같은 서버에서는 전송 확인이 두 번(바로 보낸 것 + 중계) 올 수 있어 비웁니다. 프론트는 id로 중복을 없앱니다. */
        void drainEvents() throws InterruptedException {
            while (events.poll(300, TimeUnit.MILLISECONDS) != null) {
                // 비우기
            }
        }
    }

    private record MapFrameHandler(BlockingQueue<Map<String, Object>> queue) implements StompFrameHandler {

        @Override
        public Type getPayloadType(StompHeaders headers) {
            return Map.class;
        }

        @Override
        @SuppressWarnings("unchecked")
        public void handleFrame(StompHeaders headers, Object payload) {
            queue.add((Map<String, Object>) payload);
        }
    }

    /**
     * ERROR 프레임의 message 헤더(거절 코드)를 모읍니다. 본문이 비어 있어 변환에 실패하면 클라이언트가 handleFrame 대신
     * handleException으로 넘기므로 두 곳 모두에서 받습니다.
     */
    private static class ErrorCapturingHandler extends StompSessionHandlerAdapter {

        final BlockingQueue<String> errors = new LinkedBlockingQueue<>();

        @Override
        public void handleFrame(StompHeaders headers, Object payload) {
            capture(headers);
        }

        @Override
        public void handleException(StompSession session, StompCommand command, StompHeaders headers, byte[] payload,
                                    Throwable exception) {
            if (command == StompCommand.ERROR) {
                capture(headers);
            }
        }

        private void capture(StompHeaders headers) {
            String message = headers.getFirst("message");
            if (message != null) {
                errors.add(message);
            }
        }
    }

    // ---- 데이터 ----

    private long insertUser(String username) {
        long id = jdbc.queryForObject("INSERT INTO users (username, email) VALUES (?, ?) RETURNING id",
                Long.class, username, username + "@example.com");
        jdbc.update("""
                INSERT INTO user_terms_agreements (user_id, terms_id, agreed_at)
                SELECT ?, id, now() FROM terms WHERE is_required = TRUE
                """, id);
        users.add(id);
        return id;
    }

    private String usernameOf(long userId) {
        return jdbc.queryForObject("SELECT username FROM users WHERE id = ?", String.class, userId);
    }

    private String publicIdOf(long userId) {
        return jdbc.queryForObject("SELECT CAST(public_id AS TEXT) FROM users WHERE id = ?", String.class, userId);
    }

    private int countMessages() {
        return jdbc.queryForObject("SELECT count(*) FROM messages WHERE conversation_id = ?", Integer.class, conversation);
    }

    private static String randomUsername() {
        return "s" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }
}
