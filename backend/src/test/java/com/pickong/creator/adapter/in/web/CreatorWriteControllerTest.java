package com.pickong.creator.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pickong.common.error.GlobalExceptionHandler;
import com.pickong.common.security.AdminPrincipal;
import com.pickong.common.security.LoginUser;
import com.pickong.common.web.CurrentAdminArgumentResolver;
import com.pickong.common.web.CurrentUserArgumentResolver;
import com.pickong.creator.adapter.in.web.admin.AdminCreatorApplicationController;
import com.pickong.creator.application.dto.MyCreatorStatus;
import com.pickong.creator.application.dto.CreatorApplicationView;
import com.pickong.creator.application.port.in.CreatorReviewUseCase;
import com.pickong.creator.application.port.in.CreatorUseCase;
import com.pickong.creator.application.port.in.PayoutAccountUseCase;
import com.pickong.creator.domain.CreatorDomainException;
import com.pickong.creator.domain.vo.CreatorApplicationCategory;
import com.pickong.creator.domain.vo.CreatorApplicationStatus;
import com.pickong.creator.domain.vo.CreatorStatus;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class CreatorWriteControllerTest {

    @Mock CreatorUseCase members;
    @Mock CreatorReviewUseCase reviews;
    @Mock PayoutAccountUseCase payoutAccounts;
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.standaloneSetup(new CreatorController(members, payoutAccounts),
                new AdminCreatorApplicationController(reviews))
                .setControllerAdvice(new GlobalExceptionHandler(), new CreatorHttpExceptionHandler())
                .setCustomArgumentResolvers(new CurrentUserArgumentResolver(), new CurrentAdminArgumentResolver())
                .setMessageConverters(new StringHttpMessageConverter(StandardCharsets.UTF_8),
                        new JacksonJsonHttpMessageConverter(JsonMapper.builder().build()))
                .build();
    }

    @AfterEach
    void clearPrincipal() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void memberOverviewWithNoApplicationsUsesTheExplicitContract() throws Exception {
        authenticate(new LoginUser(11L));
        given(members.myStatus(11L)).willReturn(MyCreatorStatus.from(null, List.of(), null));
        mvc.perform(get("/me/creator").queryParam("userId", "22"))
                .andExpect(status().isOk()).andExpect(content().json("""
                        {"status":"NONE","application":null,"history":[],"account":null,"feeRate":null}
                        """, JsonCompareMode.STRICT));
    }

    @Test
    void memberOverviewReturnsTheGradeFeeRateAsADecimal() throws Exception {
        authenticate(new LoginUser(11L));
        given(members.myStatus(11L)).willReturn(MyCreatorStatus.from(CreatorStatus.APPROVED, List.of(), new BigDecimal("0.30")));
        mvc.perform(get("/me/creator"))
                .andExpect(status().isOk()).andExpect(content().json("""
                        {"status":"APPROVED","application":null,"history":[],"account":null,"feeRate":0.30}
                        """, JsonCompareMode.STRICT));
    }

    @Test
    void rejectsCoercedMemberOrAdminRequestFieldsBeforeCallingApplication() throws Exception {
        authenticate(new LoginUser(11L));
        mvc.perform(post("/creators/apply").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"category\":true,\"intro\":\"1234567890\",\"plan\":\"계획\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
        mvc.perform(post("/creators/apply").contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));

        authenticate(new AdminPrincipal(12L));
        mvc.perform(patch("/admin/creators/apply/f7a49b9d-716d-49d4-85d1-32ec1bb4fd45")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"approve\":\"true\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
        mvc.perform(patch("/admin/creators/apply/f7a49b9d-716d-49d4-85d1-32ec1bb4fd45")
                        .contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
        verifyNoInteractions(members, reviews);
    }

    @Test
    void validMemberRequestUsesTheAuthenticatedMemberAndReturnsCreated() throws Exception {
        authenticate(new LoginUser(11L));
        UUID id = UUID.randomUUID();
        given(members.apply(11L, new CreatorUseCase.ApplyCommand("FOOD", "1234567890", "계획", null)))
                .willReturn(new CreatorApplicationView(id, CreatorApplicationCategory.FOOD, "1234567890", "계획",
                        null, CreatorApplicationStatus.PENDING, OffsetDateTime.parse("2026-12-01T04:00:00Z"), null, null));
        mvc.perform(post("/creators/apply").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"category\":\"FOOD\",\"intro\":\"1234567890\",\"plan\":\"계획\",\"userId\":22}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    void corruptedSnapshotIsASanitizedServerError(CapturedOutput output) throws Exception {
        authenticate(new LoginUser(11L));
        given(members.myStatus(11L)).willThrow(
                new CreatorDomainException(CreatorDomainException.Reason.INVALID_SNAPSHOT, "internal fixture"));
        mvc.perform(get("/me/creator")).andExpect(status().isInternalServerError())
                .andExpect(content().json("""
                        {"status":500,"code":"INTERNAL_SERVER_ERROR","message":"서버 오류가 발생했습니다"}
                        """, JsonCompareMode.STRICT));
        // 전역 안전망이 아니라 크리에이터 전용 핸들러가 처리해야 원인이 로그에 남음
        assertThat(output).contains("크리에이터 데이터 무결성 오류 (INVALID_SNAPSHOT)")
                .doesNotContain("처리되지 않은 예외");
    }

    private static void authenticate(Object principal) {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
    }
}
