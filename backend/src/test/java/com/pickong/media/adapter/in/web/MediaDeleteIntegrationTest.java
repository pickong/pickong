package com.pickong.media.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pickong.TestcontainersConfiguration;
import com.pickong.common.security.LoginUser;
import jakarta.persistence.EntityManager;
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
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.annotation.Transactional;

/**
 * 사진 삭제 API를 실제 보안 필터와 DB로 확인함 (#172)
 * 게시물에 붙은 사진 확인은 feed_photos를 읽는 조회 SQL이라 실제 DB가 필요함. 저장소 파일 삭제는 MediaDeleteServiceTest에서 확인
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, MediaUploadIntegrationTest.FakeStorageConfig.class})
@Transactional
class MediaDeleteIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    EntityManager entityManager;

    private long me;
    private long other;

    @BeforeEach
    void setUp() {
        me = insertUser();
        other = insertUser();
    }

    @Test
    @DisplayName("게시물에 안 붙은 내 사진: 204, 기록이 지워짐")
    void deletesUnusedPhoto() throws Exception {
        long photo = media(me);

        delete(me, photo).andExpect(status().isNoContent());
        entityManager.flush();

        assertThat(jdbc.queryForObject("SELECT count(*) FROM media_files WHERE id = ?", Long.class, photo)).isZero();
    }

    @Test
    @DisplayName("게시물에 붙은 사진은 409 MEDIA_IN_USE, 기록도 그대로")
    void attachedPhoto() throws Exception {
        long photo = media(me);
        long feed = jdbc.queryForObject("INSERT INTO feeds (user_id, content, visibility) VALUES (?, '본문', 'PUBLIC') RETURNING id",
                Long.class, me);
        jdbc.update("INSERT INTO feed_photos (feed_id, media_file_id, sort_order) VALUES (?, ?, 0)", feed, photo);

        delete(me, photo).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("MEDIA_IN_USE"));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM media_files WHERE id = ?", Long.class, photo)).isEqualTo(1);
    }

    @Test
    @DisplayName("남의 사진 · 없는 사진 404, 0 이하 id 400, 비로그인 401")
    void errors() throws Exception {
        long others = media(other);

        delete(me, others).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("MEDIA_NOT_FOUND"));
        delete(me, Long.MAX_VALUE).andExpect(status().isNotFound());
        delete(me, 0L).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("사진 id를 확인해 주세요."));
        mvc.perform(MockMvcRequestBuilders.delete("/api/v1/media/" + others)
                        .servletPath("/api/v1").with(csrf()))
                .andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM media_files WHERE id = ?", Long.class, others)).isEqualTo(1);
    }

    private ResultActions delete(long userId, long mediaId) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.delete("/api/v1/media/" + mediaId)
                .servletPath("/api/v1").with(csrf()).with(authentication(UsernamePasswordAuthenticationToken.authenticated(
                        new LoginUser(userId), null, List.of(new SimpleGrantedAuthority("ROLE_USER"))))));
    }

    private long media(long owner) {
        return jdbc.queryForObject("INSERT INTO media_files (user_id, status, storage_key, url) VALUES (?, 'UPLOADED', ?, 'u') RETURNING id",
                Long.class, owner, "feeds/" + UUID.randomUUID() + ".webp");
    }

    private long insertUser() {
        String username = "d" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        long id = jdbc.queryForObject("INSERT INTO users (username, email) VALUES (?, ?) RETURNING id",
                Long.class, username, username + "@example.com");
        // 필수 약관 재동의 필터에 걸리지 않도록 동의해 둠
        jdbc.update("""
                INSERT INTO user_terms_agreements (user_id, terms_id, agreed_at)
                SELECT ?, id, now() FROM terms WHERE is_required = TRUE
                """, id);
        return id;
    }
}
