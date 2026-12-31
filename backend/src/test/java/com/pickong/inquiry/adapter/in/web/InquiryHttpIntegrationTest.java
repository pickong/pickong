package com.pickong.inquiry.adapter.in.web;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pickong.TestcontainersConfiguration;
import com.pickong.common.security.LoginUser;
import java.util.List;
import java.util.UUID;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/** 회원 문의 API의 HTTP 입력 검증 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class InquiryHttpIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void missingTypeUsesKoreanValidationMessage() throws Exception {
        mvc.perform(as(user(), json(post("/api/v1/inquiries"), "{\"content\":\"도움이 필요해요\"}")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("문의 유형은 필수입니다."));
    }

    @Test
    void unknownTypeOrBrokenJsonUsesDefaultMessage() throws Exception {
        long member = user();
        for (String body : List.of("{\"type\":\"UNKNOWN\",\"content\":\"문의\"}", "{\"type\":")) {
            mvc.perform(as(member, json(post("/api/v1/inquiries"), body)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                    .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
        }
    }

    @Test
    void listWithoutPageSucceedsAndInvalidPageOrIdUsesDefaultMessage() throws Exception {
        long member = user();
        mvc.perform(as(member, get("/api/v1/inquiries").servletPath("/api/v1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray());
        mvc.perform(as(member, get("/api/v1/inquiries").servletPath("/api/v1").param("page", "x")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
        mvc.perform(as(member, get("/api/v1/inquiries/not-a-uuid").servletPath("/api/v1")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.servletPath("/api/v1").contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static MockHttpServletRequestBuilder as(long userId, MockHttpServletRequestBuilder request) {
        return request.with(csrf()).with(authentication(new UsernamePasswordAuthenticationToken(
                new LoginUser(userId), null, List.of(new SimpleGrantedAuthority("ROLE_USER")))));
    }

    private long user() {
        String name = "t" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        return jdbc.queryForObject("INSERT INTO users(username, status) VALUES (?, 'ACTIVE') RETURNING id", Long.class, name);
    }
}
