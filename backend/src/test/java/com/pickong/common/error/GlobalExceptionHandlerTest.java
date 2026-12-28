package com.pickong.common.error;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.validation.constraints.Min;
import java.sql.SQLException;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 실서버로 재현하기 어려운 경우(안전망 500, 406, DB 무결성 오류, @Validated 없는 파라미터 검증)를 확인합니다. */
class GlobalExceptionHandlerTest {

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new TestController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void 예상하지_못한_예외는_500이고_응답에_예외_원문을_넣지_않는다() throws Exception {
        mvc.perform(get("/test/unexpected"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"))
                .andExpect(jsonPath("$.message").value(CommonErrorCode.INTERNAL_SERVER_ERROR.getMessage()))
                .andExpect(jsonPath("$.message").value(Matchers.not(Matchers.containsString("secret"))));
    }

    @Test
    void 따로_처리하지_않은_Spring_4xx_예외는_상태_코드를_지킨다() throws Exception {
        mvc.perform(get("/test/csv").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotAcceptable())
                .andExpect(jsonPath("$.status").value(406))
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"));
    }

    @Test
    void UNIQUE_위반은_409_그_외_무결성_오류는_500() throws Exception {
        mvc.perform(get("/test/duplicate"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_REQUEST"));
        mvc.perform(get("/test/foreign-key"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"));
    }

    @Test
    void Validated가_없는_컨트롤러의_파라미터_검증_실패는_직접_쓴_메시지로_400() throws Exception {
        mvc.perform(get("/test/validated").param("size", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("size는 1 이상이어야 합니다"));
    }

    @RestController
    static class TestController {

        @GetMapping("/test/unexpected")
        String unexpected() {
            throw new IllegalStateException("secret internal state");
        }

        @GetMapping(value = "/test/csv", produces = "text/csv")
        String csv() {
            return "a,b";
        }

        @GetMapping("/test/duplicate")
        String duplicate() {
            throw new DataIntegrityViolationException("dup", new SQLException("duplicate key", "23505"));
        }

        @GetMapping("/test/foreign-key")
        String foreignKey() {
            throw new DataIntegrityViolationException("fk", new SQLException("fk violation", "23503"));
        }

        @GetMapping("/test/validated")
        String validated(@RequestParam @Min(value = 1, message = "size는 1 이상이어야 합니다") int size) {
            return "ok";
        }
    }
}
