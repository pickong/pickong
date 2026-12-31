package com.pickong.conversation.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pickong.feed.FeedTestIds;
import com.jayway.jsonpath.JsonPath;
import com.pickong.TestcontainersConfiguration;
import com.pickong.common.security.LoginUser;
import com.pickong.conversation.application.port.out.MessagePersistencePort;
import com.pickong.conversation.domain.ConversationErrorCode;
import com.pickong.conversation.domain.model.Message;
import com.pickong.conversation.domain.vo.MessageAttachment;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

/**
 * 대화방 HTTP API: 실제 보안 필터 · 마이그레이션(V23) · 조회 SQL을 함께 확인합니다. 테스트마다 롤백합니다.
 * 메시지 보내기 API가 없으므로(STOMP 이슈) 메시지는 JDBC로 직접 넣습니다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class ConversationIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    MessagePersistencePort messagePersistence;

    private long me;
    private String myName;
    private long jimin;
    private String jiminName;
    private long minsu;
    private String minsuName;
    /** 넣는 메시지마다 1초씩 늦게: id 순서와 시각 순서를 같게, 참여 시각보다 뒤로 */
    private int messageSeq;

    @BeforeEach
    void setUp() {
        myName = randomUsername();
        me = insertUser(myName, null);
        jiminName = randomUsername();
        jimin = insertUser(jiminName, "지민");
        minsuName = randomUsername();
        minsu = insertUser(minsuName, null);
    }

    @Test
    @DisplayName("1:1 열기: 처음엔 201로 만들고, 상대가 반대로 열어도 같은 대화방을 200으로 (아이디는 대소문자 무시)")
    void openDirectCreatesOnce() throws Exception {
        String jiminPublicId = publicIdOf(jimin);

        String id = openId(me, jiminName, 201);
        open(me, jiminName.toUpperCase())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id));
        open(jimin, myName)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id));

        open(me, jiminName)
                .andExpect(jsonPath("$.partner.id").value(jiminPublicId))
                .andExpect(jsonPath("$.partner.username").value(jiminName))
                .andExpect(jsonPath("$.partner.nickname").value("지민"))
                .andExpect(jsonPath("$.partner.profileImageUrl").value(nullValue()))
                .andExpect(jsonPath("$.lastMessage").value(nullValue()))
                .andExpect(jsonPath("$.unreadCount").value(0))
                .andExpect(jsonPath("$.updatedAt").isNotEmpty());
        Integer rows = jdbc.queryForObject("SELECT count(*) FROM conversations WHERE direct_key = ?", Integer.class,
                Math.min(me, jimin) + ":" + Math.max(me, jimin));
        org.assertj.core.api.Assertions.assertThat(rows).isEqualTo(1);
    }

    @Test
    @DisplayName("1:1 열기 실패: 나 자신 400, 없는 아이디 · 정지 회원 404, 빈 아이디 400")
    void openDirectFailures() throws Exception {
        open(me, myName)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SELF_CONVERSATION_NOT_ALLOWED"));
        open(me, "nobody_here")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("USER_NOT_FOUND"));
        jdbc.update("UPDATE users SET status = 'SUSPENDED' WHERE id = ?", minsu);
        open(me, minsuName)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("USER_NOT_FOUND"));
        open(me, " ")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("대화할 상대를 골라 주세요."));
        mvc.perform(post("/api/v1/conversations/direct").servletPath("/api/v1")
                .with(authentication(member(me))).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
    }

    @Test
    @DisplayName("차단 사이 1:1 열기: 대화방이 없으면 내가 차단 409 CANNOT_CHAT_BLOCKED · 상대가 차단 404 USER_NOT_FOUND, 만들지 않음")
    void openDirectBlockedWithoutRoom() throws Exception {
        jdbc.update("INSERT INTO user_blocks (blocker_id, blocked_id) VALUES (?, ?)", me, jimin);
        open(me, jiminName)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CANNOT_CHAT_BLOCKED"));
        open(jimin, myName)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("USER_NOT_FOUND"));
        Integer rows = jdbc.queryForObject("SELECT count(*) FROM conversations WHERE direct_key = ?", Integer.class,
                Math.min(me, jimin) + ":" + Math.max(me, jimin));
        assertThat(rows).isZero();

        // 차단을 풀면 다시 만들 수 있음
        jdbc.update("DELETE FROM user_blocks WHERE blocker_id = ?", me);
        openId(me, jiminName, 201);
    }

    @Test
    @DisplayName("차단 사이여도 이미 있는 1:1은 200으로 열리고 내역 · 목록이 보인다. blockedByMe는 차단한 쪽만 true")
    void openDirectBlockedWithRoom() throws Exception {
        String id = openId(me, jiminName, 201);
        insertMessage(Long.parseLong(id), jimin, "안녕");
        open(me, jiminName).andExpect(jsonPath("$.blockedByMe").value(false));

        // 차단은 그 메시지 뒤에 (메시지 시각이 지금 + n초라 차단 시각도 그 뒤로 맞춤)
        jdbc.update("INSERT INTO user_blocks (blocker_id, blocked_id, created_at) VALUES (?, ?, ?)", me, jimin,
                OffsetDateTime.now().plusSeconds(messageSeq + 1));
        open(me, jiminName)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.blockedByMe").value(true));
        open(jimin, myName)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.blockedByMe").value(false));
        list(me).andExpect(jsonPath("$[0].id").value(id)).andExpect(jsonPath("$[0].blockedByMe").value(true));
        list(jimin).andExpect(jsonPath("$[0].blockedByMe").value(false));
        detail(me, id).andExpect(jsonPath("$.blockedByMe").value(true));
        messages(me, id, "").andExpect(jsonPath("$.items[0].text").value("안녕"));
    }

    @Test
    @DisplayName("나에게 숨긴 메시지(나를 차단한 상대가 보낸 1:1): 내역 · 마지막 메시지 · 안 읽은 수 · 읽음에서 못 보고, 차단을 풀어도 그대로")
    void hiddenMessages() throws Exception {
        String id = openId(me, jiminName, 201);
        long conversation = Long.parseLong(id);
        long before = insertMessage(conversation, jimin, "차단 전");
        jdbc.update("INSERT INTO user_blocks (blocker_id, blocked_id, created_at) VALUES (?, ?, ?)", me, jimin,
                OffsetDateTime.now().plusSeconds(messageSeq + 1));
        messageSeq++;
        long hidden = insertMessage(conversation, jimin, "차단 중");
        jdbc.update("INSERT INTO message_hidden_users (message_id, user_id) VALUES (?, ?)", hidden, me);

        // 차단을 풀어도 받는 사람(나)에게는 보이지 않음
        jdbc.update("DELETE FROM user_blocks WHERE blocker_id = ?", me);
        messages(me, id, "").andExpect(jsonPath("$.items[*].text", contains("차단 전")));
        detail(me, id).andExpect(jsonPath("$.lastMessage.text").value("차단 전"))
                .andExpect(jsonPath("$.unreadCount").value(1));
        unread(me).andExpect(jsonPath("$.count").value(1));
        // '마지막까지 읽음'은 숨긴 메시지까지 가지 않고, 숨긴 메시지를 직접 읽음으로 보내면 404
        read(me, id, null).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT last_read_message_id FROM conversation_members WHERE conversation_id = ? AND user_id = ?",
                Long.class, conversation, me)).isEqualTo(before);
        read(me, id, String.valueOf(hidden)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MESSAGE_NOT_FOUND"));

        // 보낸 사람은 평소처럼 봄
        messages(jimin, id, "").andExpect(jsonPath("$.items[*].text", contains("차단 전", "차단 중")));
        detail(jimin, id).andExpect(jsonPath("$.lastMessage.text").value("차단 중"));
    }

    @Test
    @DisplayName("목록: 메시지가 있는 내 대화방만, 마지막 메시지가 최근인 순서, 프론트 ConversationDto 모양")
    void listShape() throws Exception {
        long withJimin = Long.parseLong(openId(me, jiminName, 201));
        long withMinsu = Long.parseLong(openId(me, minsuName, 201));
        openId(jimin, minsuName, 201); // 남의 대화방
        insertMessage(withJimin, jimin, "안녕");
        long mine = insertMessage(withJimin, me, "반가워");
        insertMessage(withMinsu, minsu, "점심?");

        list(me)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[*].id", contains(String.valueOf(withMinsu), String.valueOf(withJimin))))
                .andExpect(jsonPath("$[0].unreadCount").value(1))
                .andExpect(jsonPath("$[0].lastMessage.text").value("점심?"))
                .andExpect(jsonPath("$[0].lastMessage.isMine").value(false))
                .andExpect(jsonPath("$[1].unreadCount").value(1))
                .andExpect(jsonPath("$[1].lastMessage.id").value(String.valueOf(mine)))
                .andExpect(jsonPath("$[1].lastMessage.conversationId").value(String.valueOf(withJimin)))
                .andExpect(jsonPath("$[1].lastMessage.senderId").value(publicIdOf(me)))
                .andExpect(jsonPath("$[1].lastMessage.isMine").value(true))
                .andExpect(jsonPath("$[1].lastMessage.text").value("반가워"))
                .andExpect(jsonPath("$[1].lastMessage.attachment").value(nullValue()))
                .andExpect(jsonPath("$[1].updatedAt").isNotEmpty());
    }

    @Test
    @DisplayName("메시지가 없는 대화방은 목록에 없지만 상세로는 볼 수 있다")
    void emptyConversationOnlyInDetail() throws Exception {
        String id = openId(me, jiminName, 201);

        list(me).andExpect(jsonPath("$", hasSize(0)));
        detail(me, id)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.lastMessage").value(nullValue()));
    }

    @Test
    @DisplayName("참여하지 않은 대화방은 상세 · 내역 · 읽음 · 나가기 모두 404 CONVERSATION_NOT_FOUND")
    void nonMemberSeesNothing() throws Exception {
        String id = openId(jimin, minsuName, 201);

        detail(me, id).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CONVERSATION_NOT_FOUND"));
        messages(me, id, "").andExpect(status().isNotFound());
        read(me, id, null).andExpect(status().isNotFound());
        leave(me, id).andExpect(status().isNotFound());
        detail(me, "987654321").andExpect(status().isNotFound());
        detail(me, "abc")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
    }

    @Test
    @DisplayName("내역: 최신 size개를 오래된 순으로, cursor로 이전 내역, after로 새 메시지")
    void messagePaging() throws Exception {
        String id = openId(me, jiminName, 201);
        long conversation = Long.parseLong(id);
        long m1 = insertMessage(conversation, me, "1");
        long m2 = insertMessage(conversation, jimin, "2");
        long m3 = insertMessage(conversation, me, "3");
        long m4 = insertMessage(conversation, jimin, "4");
        long m5 = insertMessage(conversation, jimin, "5");

        messages(me, id, "size=2")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].text", contains("4", "5")))
                .andExpect(jsonPath("$.nextCursor").value(String.valueOf(m4)));
        messages(me, id, "size=2&cursor=" + m4)
                .andExpect(jsonPath("$.items[*].text", contains("2", "3")))
                .andExpect(jsonPath("$.nextCursor").value(String.valueOf(m2)));
        messages(me, id, "size=2&cursor=" + m2)
                .andExpect(jsonPath("$.items[*].id", contains(String.valueOf(m1))))
                .andExpect(jsonPath("$.nextCursor").value(nullValue()));

        messages(me, id, "size=2&after=" + m1)
                .andExpect(jsonPath("$.items[*].text", contains("2", "3")))
                .andExpect(jsonPath("$.nextCursor").value(String.valueOf(m3)));
        messages(me, id, "size=2&after=" + m3)
                .andExpect(jsonPath("$.items[*].text", contains("4", "5")))
                .andExpect(jsonPath("$.nextCursor").value(nullValue()));
        messages(me, id, "after=" + m5)
                .andExpect(jsonPath("$.items", hasSize(0)));
    }

    @Test
    @DisplayName("내역 입력 오류: cursor와 after를 함께, size 범위 밖은 400 INVALID_INPUT")
    void messagePagingInvalid() throws Exception {
        String id = openId(me, jiminName, 201);

        messages(me, id, "")
                .andExpect(status().isOk());
        messages(me, id, "cursor=5&after=3")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"));
        messages(me, id, "cursor=0")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("cursor를 확인해 주세요."));
        messages(me, id, "after=0")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("after를 확인해 주세요."));
        messages(me, id, "size=0")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("size는 1 이상이어야 합니다"));
        messages(me, id, "size=101")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("size는 100 이하이어야 합니다"));
        messages(me, id, "cursor=abc")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
        messages(me, id, "size=x")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
    }

    @Test
    @DisplayName("지운 메시지는 내역 · 마지막 메시지 · 안 읽은 수에서 빠진다")
    void deletedMessagesAreHidden() throws Exception {
        String id = openId(me, jiminName, 201);
        long conversation = Long.parseLong(id);
        insertMessage(conversation, jimin, "남음");
        long deleted = insertMessage(conversation, jimin, "지움");
        jdbc.update("UPDATE messages SET deleted_at = now() WHERE id = ?", deleted);

        messages(me, id, "").andExpect(jsonPath("$.items[*].text", contains("남음")));
        detail(me, id)
                .andExpect(jsonPath("$.lastMessage.text").value("남음"))
                .andExpect(jsonPath("$.unreadCount").value(1));
    }

    @Test
    @DisplayName("읽음: 보낸 위치까지, 뒤로 가지 않음, 본문이 없으면 마지막 메시지까지. 조회만으로는 읽지 않음")
    void markRead() throws Exception {
        String withJimin = openId(me, jiminName, 201);
        String withMinsu = openId(me, minsuName, 201);
        long j1 = insertMessage(Long.parseLong(withJimin), jimin, "j1");
        long j2 = insertMessage(Long.parseLong(withJimin), jimin, "j2");
        insertMessage(Long.parseLong(withJimin), me, "내 메시지는 안 읽은 수에 안 셈");
        insertMessage(Long.parseLong(withMinsu), minsu, "m1");

        unread(me).andExpect(jsonPath("$.count").value(3));
        messages(me, withJimin, "");
        unread(me).andExpect(jsonPath("$.count").value(3));

        read(me, withJimin, String.valueOf(j1)).andExpect(status().isNoContent());
        detail(me, withJimin).andExpect(jsonPath("$.unreadCount").value(1));

        read(me, withJimin, String.valueOf(j2)).andExpect(status().isNoContent());
        read(me, withJimin, String.valueOf(j1)).andExpect(status().isNoContent());
        detail(me, withJimin).andExpect(jsonPath("$.unreadCount").value(0));
        Long stored = jdbc.queryForObject(
                "SELECT last_read_message_id FROM conversation_members WHERE conversation_id = ? AND user_id = ?",
                Long.class, Long.parseLong(withJimin), me);
        org.assertj.core.api.Assertions.assertThat(stored).isEqualTo(j2);

        read(me, withMinsu, null).andExpect(status().isNoContent());
        unread(me).andExpect(jsonPath("$.count").value(0));
    }

    @Test
    @DisplayName("읽음 위치: 1:1은 나와 상대 2개, 상대가 읽으면 바뀌고, 상대가 나가도 마지막 읽은 위치 그대로 남는다")
    void readPositions() throws Exception {
        String id = openId(me, jiminName, 201);
        long conversation = Long.parseLong(id);
        String jiminId = publicIdOf(jimin);
        long first = insertMessage(conversation, me, "첫 메시지");

        detail(me, id)
                .andExpect(jsonPath("$.readPositions", hasSize(2)))
                .andExpect(jsonPath("$.readPositions[?(@.userId == '" + jiminId + "')].lastReadMessageId",
                        contains(nullValue())));

        read(jimin, id, String.valueOf(first)).andExpect(status().isNoContent());
        detail(me, id).andExpect(jsonPath("$.readPositions[?(@.userId == '" + jiminId + "')].lastReadMessageId",
                contains(String.valueOf(first))));

        // 상대가 다음 메시지를 읽지 않고 나가도 위치는 first에 머물러, 내 두 번째 메시지는 계속 안 읽음으로 보입니다.
        insertMessage(conversation, me, "두 번째 메시지");
        leave(jimin, id).andExpect(status().isNoContent());
        detail(me, id)
                .andExpect(jsonPath("$.partner.username").value(jiminName))
                .andExpect(jsonPath("$.readPositions", hasSize(2)))
                .andExpect(jsonPath("$.readPositions[?(@.userId == '" + jiminId + "')].lastReadMessageId",
                        contains(String.valueOf(first))));
        list(me).andExpect(jsonPath("$[0].readPositions", hasSize(2)));
    }

    @Test
    @DisplayName("사진 재사용 마지막 방어: 앱의 확인을 지나쳐 같은 사진으로 저장해도 DB UNIQUE가 막고 409 MESSAGE_IMAGE_IN_USE로 바뀜")
    void imageUniqueTranslated() throws Exception {
        long conversation = Long.parseLong(openId(me, jiminName, 201));
        long media = insertMedia(jimin);
        insertImageMessage(conversation, jimin, media);
        Message again = Message.write(conversation, jimin, UUID.randomUUID(), "", MessageAttachment.image(media),
                OffsetDateTime.now());

        assertThatThrownBy(() -> messagePersistence.save(again))
                .extracting("errorCode").isEqualTo(ConversationErrorCode.MESSAGE_IMAGE_IN_USE);
    }

    @Test
    @DisplayName("장소 실제 삭제 경합 마지막 방어: 확인 뒤 장소 행이 사라져 FK 위반이 나도 500이 아니라 404 PLACE_NOT_FOUND")
    void placeForeignKeyTranslated() throws Exception {
        long conversation = Long.parseLong(openId(me, jiminName, 201));
        Message gone = Message.write(conversation, jimin, UUID.randomUUID(), "", MessageAttachment.place(Long.MAX_VALUE),
                OffsetDateTime.now());

        assertThatThrownBy(() -> messagePersistence.save(gone))
                .extracting("errorCode").isEqualTo(ConversationErrorCode.PLACE_NOT_FOUND);
    }

    @Test
    @DisplayName("게시물 삭제 경합 마지막 방어: 확인 뒤 작성자가 게시물을 지워(실제 삭제) FK 위반이 나도 500이 아니라 404 POST_NOT_FOUND")
    void postForeignKeyTranslated() throws Exception {
        long conversation = Long.parseLong(openId(me, jiminName, 201));
        Message gone = Message.write(conversation, jimin, UUID.randomUUID(), "", MessageAttachment.post(Long.MAX_VALUE),
                OffsetDateTime.now());

        assertThatThrownBy(() -> messagePersistence.save(gone))
                .extracting("errorCode").isEqualTo(ConversationErrorCode.POST_NOT_FOUND);
    }

    @Test
    @DisplayName("사진 메시지: 내역 · 마지막 메시지에 고정 주소 첨부, 주소를 열면 302로 서명된 비공개 저장소 주소(9분 캐시, private)")
    void imageMessage() throws Exception {
        String id = openId(me, jiminName, 201);
        long conversation = Long.parseLong(id);
        long media = insertMedia(jimin);
        long photo = insertImageMessage(conversation, jimin, media);
        String path = "/api/v1/conversations/" + id + "/messages/" + photo + "/image";

        messages(me, id, "")
                .andExpect(jsonPath("$.items[0].text").value(nullValue()))
                .andExpect(jsonPath("$.items[0].attachment.type").value("IMAGE"))
                .andExpect(jsonPath("$.items[0].attachment.url").value(path));
        detail(me, id).andExpect(jsonPath("$.lastMessage.attachment.url").value(path));

        image(me, id, photo)
                .andExpect(status().isFound())
                .andExpect(header().string("Location", containsString("/messages/")))
                .andExpect(header().string("Location", containsString("X-Amz-Signature=")))
                .andExpect(header().string("Location", containsString("X-Amz-Expires=600")))
                .andExpect(header().string("Cache-Control", "max-age=540, private"));
        // 보낸 사람도 같은 방식으로 봄
        image(jimin, id, photo).andExpect(status().isFound());
    }

    @Test
    @DisplayName("공유한 사진 · 장소 모아 보기: attachment=IMAGE · PLACE로 그 첨부 메시지만, 장소는 보여 줄 수 있는 것만, 커서로 이어 봄")
    void attachmentFilter() throws Exception {
        String id = openId(me, jiminName, 201);
        long conversation = Long.parseLong(id);
        insertMessage(conversation, jimin, "글");
        long firstPhoto = insertImageMessage(conversation, jimin, insertMedia(jimin));
        long publicPlace = insertPlaceMessage(conversation, me, null, insertPlace("PUBLIC"));
        insertPlaceMessage(conversation, jimin, null, insertPlace("PRIVATE"));
        long secondPhoto = insertImageMessage(conversation, me, insertMedia(me));

        messages(me, id, "attachment=IMAGE")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id", contains(String.valueOf(firstPhoto), String.valueOf(secondPhoto))))
                .andExpect(jsonPath("$.nextCursor").value(nullValue()));
        messages(me, id, "attachment=image&size=1")
                .andExpect(jsonPath("$.items[*].id", contains(String.valueOf(secondPhoto))))
                .andExpect(jsonPath("$.nextCursor").value(String.valueOf(secondPhoto)));
        messages(me, id, "attachment=IMAGE&size=1&cursor=" + secondPhoto)
                .andExpect(jsonPath("$.items[*].id", contains(String.valueOf(firstPhoto))));
        // 비공개 장소는 카드를 보여 줄 수 없어 빠짐
        messages(me, id, "attachment=PLACE")
                .andExpect(jsonPath("$.items[*].id", contains(String.valueOf(publicPlace))));

        messages(me, id, "attachment=POST").andExpect(status().isBadRequest());
        messages(me, id, "attachment=IMAGE&after=1").andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("장소 메시지: 내역 · 마지막 메시지에 지금 장소 정보의 카드. 지우면(soft delete) · 비공개로 바뀌면 place null")
    void placeMessage() throws Exception {
        String id = openId(me, jiminName, 201);
        long conversation = Long.parseLong(id);
        long place = insertPlace("PUBLIC");
        String placeId = jdbc.queryForObject("SELECT public_id::text FROM places WHERE id = ?", String.class, place);
        insertPlaceMessage(conversation, jimin, "여기 어때?", place);

        messages(me, id, "")
                .andExpect(jsonPath("$.items[0].text").value("여기 어때?"))
                .andExpect(jsonPath("$.items[0].attachment.type").value("PLACE"))
                .andExpect(jsonPath("$.items[0].attachment.place.id").value(placeId))
                .andExpect(jsonPath("$.items[0].attachment.place.name").value("대화 카페"))
                .andExpect(jsonPath("$.items[0].attachment.place.region").value("성수"))
                .andExpect(jsonPath("$.items[0].attachment.place.lat").value(37.5))
                .andExpect(jsonPath("$.items[0].attachment.place.isCustom").value(false));
        detail(me, id).andExpect(jsonPath("$.lastMessage.attachment.place.id").value(placeId));
        list(me).andExpect(jsonPath("$[0].lastMessage.attachment.place.id").value(placeId));

        // 장소 정보가 바뀌면 카드도 바뀜 (보낼 때 복사하지 않음)
        jdbc.update("UPDATE places SET name = '새 이름' WHERE id = ?", place);
        messages(me, id, "").andExpect(jsonPath("$.items[0].attachment.place.name").value("새 이름"));

        jdbc.update("UPDATE places SET visibility = 'PRIVATE' WHERE id = ?", place);
        messages(me, id, "")
                .andExpect(jsonPath("$.items[0].attachment.type").value("PLACE"))
                .andExpect(jsonPath("$.items[0].attachment.place").value(nullValue()));

        jdbc.update("UPDATE places SET visibility = 'PUBLIC', deleted_at = now() WHERE id = ?", place);
        messages(me, id, "")
                .andExpect(jsonPath("$.items[0].text").value("여기 어때?"))
                .andExpect(jsonPath("$.items[0].attachment.place").value(nullValue()));
        detail(me, id).andExpect(jsonPath("$.lastMessage.attachment.place").value(nullValue()));
    }

    @Test
    @DisplayName("게시물 메시지: 같은 메시지를 보는 사람마다 권한으로 — 팔로우하는 사람은 카드, 아닌 사람은 작성자만(post null)")
    void postMessagePerViewer() throws Exception {
        String id = openId(me, jiminName, 201);
        String authorName = randomUsername();
        long author = insertUser(authorName, "작성자");
        long feed = insertFeed(author, "FOLLOWERS", "팔로워에게만 보이는 글");
        jdbc.update("INSERT INTO follows (follower_id, followee_id) VALUES (?, ?)", jimin, author);
        insertPostMessage(Long.parseLong(id), jimin, "봐 봐", feed);

        messages(jimin, id, "")
                .andExpect(jsonPath("$.items[0].text").value("봐 봐"))
                .andExpect(jsonPath("$.items[0].attachment.type").value("POST"))
                .andExpect(jsonPath("$.items[0].attachment.author.username").value(authorName))
                .andExpect(jsonPath("$.items[0].attachment.author.nickname").value("작성자"))
                .andExpect(jsonPath("$.items[0].attachment.post.id").value(FeedTestIds.publicId(jdbc, feed)))
                .andExpect(jsonPath("$.items[0].attachment.post.excerpt").value("팔로워에게만 보이는 글"))
                .andExpect(jsonPath("$.items[0].attachment.post.imageUrl").value(nullValue()));
        messages(me, id, "")
                .andExpect(jsonPath("$.items[0].attachment.type").value("POST"))
                .andExpect(jsonPath("$.items[0].attachment.author.username").value(authorName))
                .andExpect(jsonPath("$.items[0].attachment.post").value(nullValue()));
        detail(me, id).andExpect(jsonPath("$.lastMessage.attachment.post").value(nullValue()));
        detail(jimin, id).andExpect(jsonPath("$.lastMessage.attachment.post.id").value(FeedTestIds.publicId(jdbc, feed)));

        // 나도 작성자를 팔로우하면 카드가 보임 (보낼 때 정하지 않고 볼 때마다 판단)
        jdbc.update("INSERT INTO follows (follower_id, followee_id) VALUES (?, ?)", me, author);
        messages(me, id, "").andExpect(jsonPath("$.items[0].attachment.post.id").value(FeedTestIds.publicId(jdbc, feed)));
        list(me).andExpect(jsonPath("$[0].lastMessage.attachment.post.id").value(FeedTestIds.publicId(jdbc, feed)));

        // 지우면(soft delete) 모두 작성자만
        jdbc.update("UPDATE feeds SET deleted_at = now() WHERE id = ?", feed);
        messages(jimin, id, "")
                .andExpect(jsonPath("$.items[0].attachment.author.username").value(authorName))
                .andExpect(jsonPath("$.items[0].attachment.post").value(nullValue()));
    }

    @Test
    @DisplayName("게시물 카드 차단: 작성자가 받는 사람을 차단했거나 받는 사람이 작성자를 차단했으면 작성자 · 게시물 모두 null")
    void postBlockedEitherWay() throws Exception {
        String id = openId(me, jiminName, 201);
        String authorName = randomUsername();
        long author = insertUser(authorName, "작성자");
        long feed = insertFeed(author, "PUBLIC", "전체 공개 글");
        insertPostMessage(Long.parseLong(id), jimin, null, feed);

        // 작성자가 나를 차단
        jdbc.update("INSERT INTO user_blocks (blocker_id, blocked_id) VALUES (?, ?)", author, me);
        messages(me, id, "")
                .andExpect(jsonPath("$.items[0].attachment.type").value("POST"))
                .andExpect(jsonPath("$.items[0].attachment.author").value(nullValue()))
                .andExpect(jsonPath("$.items[0].attachment.post").value(nullValue()));
        list(me).andExpect(jsonPath("$[0].lastMessage.attachment.author").value(nullValue()))
                .andExpect(jsonPath("$[0].lastMessage.attachment.post").value(nullValue()));
        // 차단 사이가 아닌 상대는 그대로 봄
        messages(jimin, id, "")
                .andExpect(jsonPath("$.items[0].attachment.author.username").value(authorName))
                .andExpect(jsonPath("$.items[0].attachment.post.excerpt").value("전체 공개 글"));

        // 반대로 내가 작성자를 차단
        jdbc.update("DELETE FROM user_blocks WHERE blocker_id = ?", author);
        jdbc.update("INSERT INTO user_blocks (blocker_id, blocked_id) VALUES (?, ?)", me, author);
        messages(me, id, "")
                .andExpect(jsonPath("$.items[0].attachment.author").value(nullValue()))
                .andExpect(jsonPath("$.items[0].attachment.post").value(nullValue()));

        // 차단을 풀면 다시 보임 (볼 때마다 판단)
        jdbc.update("DELETE FROM user_blocks WHERE blocker_id = ?", me);
        messages(me, id, "")
                .andExpect(jsonPath("$.items[0].attachment.author.username").value(authorName))
                .andExpect(jsonPath("$.items[0].attachment.post.excerpt").value("전체 공개 글"));
    }

    @Test
    @DisplayName("게시물 카드의 excerpt는 본문 첫 줄을 100자까지만 (본문 전체를 싣지 않음)")
    void postExcerpt() throws Exception {
        String id = openId(me, jiminName, 201);
        String firstLine = "가".repeat(150);
        long feed = insertFeed(jimin, "PUBLIC", firstLine + "\n둘째 줄");
        insertPostMessage(Long.parseLong(id), jimin, null, feed);

        messages(me, id, "").andExpect(jsonPath("$.items[0].attachment.post.excerpt").value("가".repeat(100)));
    }

    @Test
    @DisplayName("게시물 본문이 없으면(본문 나누기, #308) excerpt는 항목 순서상 첫 한마디 · 텍스트 글, 둘 다 없으면 빈 문자열")
    void postExcerptFallsBackToItems() throws Exception {
        String id = openId(me, jiminName, 201);
        long feed = insertFeed(jimin, "PUBLIC", null);
        long media = jdbc.queryForObject("INSERT INTO media_files (user_id, status, storage_key) VALUES (?, 'UPLOADED', ?) RETURNING id",
                Long.class, jimin, "feeds/" + java.util.UUID.randomUUID() + ".jpg");
        // 0번 사진은 본문 없음 → 1번 텍스트 글이 먼저 → 2번 한마디
        jdbc.update("INSERT INTO feed_photos (feed_id, media_file_id, sort_order) VALUES (?, ?, 0)", feed, media);
        jdbc.update("INSERT INTO feed_notes (feed_id, sort_order, content) VALUES (?, 1, '텍스트 첫 줄\n둘째 줄')", feed);
        long media2 = jdbc.queryForObject("INSERT INTO media_files (user_id, status, storage_key) VALUES (?, 'UPLOADED', ?) RETURNING id",
                Long.class, jimin, "feeds/" + java.util.UUID.randomUUID() + ".jpg");
        jdbc.update("INSERT INTO feed_photos (feed_id, media_file_id, sort_order, caption) VALUES (?, ?, 2, '한마디')", feed, media2);
        insertPostMessage(Long.parseLong(id), jimin, null, feed);
        messages(me, id, "").andExpect(jsonPath("$.items[0].attachment.post.excerpt").value("텍스트 첫 줄"));

        long empty = insertFeed(jimin, "PUBLIC", null);
        insertPostMessage(Long.parseLong(id), jimin, null, empty);
        // 메시지는 오래된 것부터: 첫 메시지 = 텍스트 글, 둘째 메시지 = 글이 없는 게시물
        messages(me, id, "").andExpect(jsonPath("$.items[*].attachment.post.excerpt",
                org.hamcrest.Matchers.containsInAnyOrder("텍스트 첫 줄", "")));
    }

    @Test
    @DisplayName("게시물 카드: 작성자는 숨김 · 나만 보기 글도 보고, 다른 사람은 숨긴 전체 공개 글을 못 봄")
    void postHiddenAndPrivate() throws Exception {
        String id = openId(me, jiminName, 201);
        long privateFeed = insertFeed(me, "PRIVATE", "나만 보기");
        long hiddenFeed = insertFeed(me, "PUBLIC", "숨긴 글");
        jdbc.update("UPDATE feeds SET hidden_at = now() WHERE id = ?", hiddenFeed);
        insertPostMessage(Long.parseLong(id), me, null, privateFeed);
        insertPostMessage(Long.parseLong(id), me, null, hiddenFeed);

        messages(me, id, "")
                .andExpect(jsonPath("$.items[0].attachment.post.excerpt").value("나만 보기"))
                .andExpect(jsonPath("$.items[1].attachment.post.excerpt").value("숨긴 글"));
        messages(jimin, id, "")
                .andExpect(jsonPath("$.items[0].attachment.post").value(nullValue()))
                .andExpect(jsonPath("$.items[1].attachment.post").value(nullValue()))
                .andExpect(jsonPath("$.items[1].attachment.author.username").value(myName));
    }

    @Test
    @DisplayName("게시물을 실제로 지우면 메시지는 남고 게시물 id만 비움(SET NULL), 카드는 작성자 · 게시물 모두 null")
    void postHardDeleteSetsNull() throws Exception {
        String id = openId(me, jiminName, 201);
        long feed = insertFeed(jimin, "PUBLIC", "전체 공개");
        long message = insertPostMessage(Long.parseLong(id), jimin, null, feed);

        jdbc.update("DELETE FROM feeds WHERE id = ?", feed);

        assertThat(jdbc.queryForObject("SELECT attachment_feed_id FROM messages WHERE id = ?", Long.class, message)).isNull();
        messages(me, id, "")
                .andExpect(jsonPath("$.items[0].attachment.type").value("POST"))
                .andExpect(jsonPath("$.items[0].attachment.author").value(nullValue()))
                .andExpect(jsonPath("$.items[0].attachment.post").value(nullValue()));
    }

    @Test
    @DisplayName("장소를 실제로 지우면 메시지는 남고 장소 id만 비움(SET NULL), 카드는 place null")
    void placeHardDeleteSetsNull() throws Exception {
        String id = openId(me, jiminName, 201);
        long place = insertPlace("PUBLIC");
        long message = insertPlaceMessage(Long.parseLong(id), jimin, null, place);

        jdbc.update("DELETE FROM places WHERE id = ?", place);

        assertThat(jdbc.queryForObject("SELECT attachment_place_id FROM messages WHERE id = ?", Long.class, message)).isNull();
        messages(me, id, "")
                .andExpect(jsonPath("$.items[0].id").value(String.valueOf(message)))
                .andExpect(jsonPath("$.items[0].text").value(nullValue()))
                .andExpect(jsonPath("$.items[0].attachment.type").value("PLACE"))
                .andExpect(jsonPath("$.items[0].attachment.place").value(nullValue()));
    }

    @Test
    @DisplayName("사진 열기 거절: 참여하지 않은 사람 · 나간 사람 404 CONVERSATION_NOT_FOUND, 사진이 없거나 다른 대화방의 메시지 404 MESSAGE_NOT_FOUND")
    void imageAccess() throws Exception {
        String id = openId(me, jiminName, 201);
        long conversation = Long.parseLong(id);
        long photo = insertImageMessage(conversation, jimin, insertMedia(jimin));
        long text = insertMessage(conversation, jimin, "글만");
        String other = openId(me, minsuName, 201);

        image(minsu, id, photo).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CONVERSATION_NOT_FOUND"));
        image(me, id, text).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("MESSAGE_NOT_FOUND"));
        image(me, other, photo).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("MESSAGE_NOT_FOUND"));

        leave(me, id).andExpect(status().isNoContent());
        image(me, id, photo).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CONVERSATION_NOT_FOUND"));
    }

    @Test
    @DisplayName("읽음 입력 오류: 다른 대화방의 메시지는 404 MESSAGE_NOT_FOUND, 숫자가 아니면 400")
    void markReadInvalid() throws Exception {
        String withJimin = openId(me, jiminName, 201);
        String withMinsu = openId(me, minsuName, 201);
        long other = insertMessage(Long.parseLong(withMinsu), minsu, "다른 대화방");

        read(me, withJimin, String.valueOf(other))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MESSAGE_NOT_FOUND"));
        read(me, withJimin, "abc")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"));
    }

    @Test
    @DisplayName("나가기: 목록 · 상세에서 사라지고, 다시 나가면 404. 상대에게는 그대로 보임")
    void leave() throws Exception {
        String id = openId(me, jiminName, 201);
        insertMessage(Long.parseLong(id), jimin, "안녕");

        leave(me, id).andExpect(status().isNoContent());

        list(me).andExpect(jsonPath("$", hasSize(0)));
        detail(me, id).andExpect(status().isNotFound());
        unread(me).andExpect(jsonPath("$.count").value(0));
        leave(me, id).andExpect(status().isNotFound());
        list(jimin).andExpect(jsonPath("$[*].id", contains(id)));
    }

    @Test
    @DisplayName("나갔던 대화방을 다시 열면 같은 대화방에 다시 참여하고, 다시 참여한 뒤의 메시지만 보인다")
    void rejoinHidesOldMessages() throws Exception {
        String id = openId(me, jiminName, 201);
        long conversation = Long.parseLong(id);
        insertMessage(conversation, jimin, "예전 메시지");
        leave(me, id).andExpect(status().isNoContent());
        // 대화를 어제 시작한 것으로 옮겨, 예전 메시지를 다시 참여한 시각(지금)보다 확실히 앞에 둡니다.
        jdbc.update("UPDATE messages SET created_at = created_at - interval '1 day' WHERE conversation_id = ?", conversation);
        jdbc.update("UPDATE conversation_members SET joined_at = joined_at - interval '1 day' WHERE conversation_id = ?",
                conversation);

        open(me, jiminName).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id));
        detail(me, id)
                .andExpect(jsonPath("$.lastMessage").value(nullValue()))
                .andExpect(jsonPath("$.unreadCount").value(0));
        messages(me, id, "").andExpect(jsonPath("$.items", hasSize(0)));

        insertMessage(conversation, jimin, "새 메시지");
        messages(me, id, "").andExpect(jsonPath("$.items[*].text", contains("새 메시지")));
        messages(jimin, id, "").andExpect(jsonPath("$.items[*].text", contains("예전 메시지", "새 메시지")));
    }

    @Test
    @DisplayName("로그인하지 않으면 401")
    void requiresLogin() throws Exception {
        mvc.perform(get("/api/v1/conversations").servletPath("/api/v1")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/conversations/unread-count").servletPath("/api/v1")).andExpect(status().isUnauthorized());
    }

    // ---- 요청 ----

    private ResultActions open(long userId, String username) throws Exception {
        return mvc.perform(post("/api/v1/conversations/direct").servletPath("/api/v1")
                .with(authentication(member(userId))).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\"}"));
    }

    private String openId(long userId, String username, int expectedStatus) throws Exception {
        String body = open(userId, username)
                .andExpect(status().is(expectedStatus))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    private ResultActions list(long userId) throws Exception {
        return mvc.perform(get("/api/v1/conversations").servletPath("/api/v1").with(authentication(member(userId))));
    }

    private ResultActions unread(long userId) throws Exception {
        return mvc.perform(get("/api/v1/conversations/unread-count").servletPath("/api/v1")
                .with(authentication(member(userId))));
    }

    private ResultActions detail(long userId, String id) throws Exception {
        return mvc.perform(get("/api/v1/conversations/" + id).servletPath("/api/v1").with(authentication(member(userId))));
    }

    private ResultActions messages(long userId, String id, String query) throws Exception {
        return mvc.perform(get("/api/v1/conversations/" + id + "/messages?" + query).servletPath("/api/v1")
                .with(authentication(member(userId))));
    }

    private ResultActions read(long userId, String id, String lastReadMessageId) throws Exception {
        var request = patch("/api/v1/conversations/" + id + "/read").servletPath("/api/v1")
                .with(authentication(member(userId))).with(csrf());
        if (lastReadMessageId != null) {
            request.contentType(MediaType.APPLICATION_JSON).content("{\"lastReadMessageId\":\"" + lastReadMessageId + "\"}");
        }
        return mvc.perform(request);
    }

    private ResultActions image(long userId, String id, long messageId) throws Exception {
        return mvc.perform(get("/api/v1/conversations/" + id + "/messages/" + messageId + "/image").servletPath("/api/v1")
                .with(authentication(member(userId))));
    }

    private ResultActions leave(long userId, String id) throws Exception {
        return mvc.perform(delete("/api/v1/conversations/" + id + "/members/me").servletPath("/api/v1")
                .with(authentication(member(userId))).with(csrf()));
    }

    // ---- 데이터 ----

    private static String randomUsername() {
        return "d" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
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

    private String publicIdOf(long userId) {
        return jdbc.queryForObject("SELECT CAST(public_id AS TEXT) FROM users WHERE id = ?", String.class, userId);
    }

    private long insertMessage(long conversationId, long senderId, String content) {
        OffsetDateTime createdAt = OffsetDateTime.now().plusSeconds(++messageSeq);
        return jdbc.queryForObject("""
                INSERT INTO messages (conversation_id, sender_id, client_message_id, content, created_at)
                VALUES (?, ?, gen_random_uuid(), ?, ?) RETURNING id
                """, Long.class, conversationId, senderId, content, createdAt);
    }

    /** 업로드 확인까지 끝난 채팅 사진 기록 */
    private long insertMedia(long userId) {
        return jdbc.queryForObject("""
                INSERT INTO media_files (user_id, status, purpose, storage_key, mime_type, size_bytes)
                VALUES (?, 'UPLOADED', 'MESSAGE', ?, 'image/webp', 1024) RETURNING id
                """, Long.class, userId, "messages/" + UUID.randomUUID() + ".webp");
    }

    private long insertPlace(String visibility) {
        return jdbc.queryForObject("""
                INSERT INTO places (source_type, name, region, location, category, visibility)
                VALUES ('SYSTEM', '대화 카페', '성수', ST_SetSRID(ST_MakePoint(127.0, 37.5), 4326)::geography, 'CAFE', ?)
                RETURNING id
                """, Long.class, visibility);
    }

    /** 장소를 붙인 메시지 (글은 선택) */
    private long insertPlaceMessage(long conversationId, long senderId, String text, long placeId) {
        OffsetDateTime createdAt = OffsetDateTime.now().plusSeconds(++messageSeq);
        return jdbc.queryForObject("""
                INSERT INTO messages (conversation_id, sender_id, client_message_id, content, attachment_type,
                                      attachment_place_id, created_at)
                VALUES (?, ?, gen_random_uuid(), ?, 'PLACE', ?, ?) RETURNING id
                """, Long.class, conversationId, senderId, text, placeId, createdAt);
    }

    private long insertFeed(long authorId, String visibility, String content) {
        return jdbc.queryForObject("INSERT INTO feeds (user_id, content, visibility) VALUES (?, ?, ?) RETURNING id",
                Long.class, authorId, content, visibility);
    }

    /** 게시물을 붙인 메시지 (글은 선택) */
    private long insertPostMessage(long conversationId, long senderId, String text, long feedId) {
        OffsetDateTime createdAt = OffsetDateTime.now().plusSeconds(++messageSeq);
        return jdbc.queryForObject("""
                INSERT INTO messages (conversation_id, sender_id, client_message_id, content, attachment_type,
                                      attachment_feed_id, created_at)
                VALUES (?, ?, gen_random_uuid(), ?, 'POST', ?, ?) RETURNING id
                """, Long.class, conversationId, senderId, text, feedId, createdAt);
    }

    /** 글 없이 사진만 보낸 메시지 */
    private long insertImageMessage(long conversationId, long senderId, long mediaId) {
        OffsetDateTime createdAt = OffsetDateTime.now().plusSeconds(++messageSeq);
        return jdbc.queryForObject("""
                INSERT INTO messages (conversation_id, sender_id, client_message_id, content, attachment_type,
                                      attachment_media_id, created_at)
                VALUES (?, ?, gen_random_uuid(), NULL, 'IMAGE', ?, ?) RETURNING id
                """, Long.class, conversationId, senderId, mediaId, createdAt);
    }

    private static UsernamePasswordAuthenticationToken member(long userId) {
        return UsernamePasswordAuthenticationToken.authenticated(
                new LoginUser(userId), null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
    }
}
