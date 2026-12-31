package com.pickong.payment.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.pickong.TestcontainersConfiguration;
import com.pickong.admin.application.port.in.AdminActionLogUseCase;
import com.pickong.collection.application.port.in.PurchaseQueryUseCase;
import com.pickong.collection.application.port.in.PurchaseRefundUseCase;
import com.pickong.collection.application.port.out.CollectionVersionPersistencePort;
import com.pickong.common.error.BusinessException;
import com.pickong.common.security.LoginUser;
import com.pickong.common.security.AdminPrincipal;
import com.pickong.common.security.AdminSessionAuthenticationFilter;
import com.pickong.payment.application.port.in.PaymentRecoveryUseCase;
import com.pickong.payment.application.port.in.PaymentUseCase;
import com.pickong.payment.application.port.in.RefundRecoveryUseCase;
import com.pickong.payment.application.port.out.GatewayApproval;
import com.pickong.payment.application.port.out.GatewayCancellation;
import com.pickong.payment.application.port.out.GatewayInquiry;
import com.pickong.collection.domain.CollectionErrorCode;
import com.pickong.payment.application.port.out.PaymentGatewayPort;
import com.pickong.payment.application.port.out.PaymentPersistencePort;
import com.pickong.payment.application.port.out.RefundPersistencePort;
import com.pickong.payment.application.service.PaymentApprovalSteps;
import com.pickong.payment.domain.PaymentErrorCode;
import com.pickong.payment.domain.model.Refund;
import com.pickong.payment.domain.vo.RefundStatus;
import com.pickong.creator.application.port.in.PayoutAccountUseCase;
import com.pickong.settlement.application.port.in.SettlementAutoCloseUseCase;
import com.pickong.settlement.application.port.in.SettlementTransitionUseCase;
import com.pickong.settlement.domain.SettlementErrorCode;
import com.pickong.settlement.application.port.in.SettlementCloseUseCase;
import com.pickong.settlement.application.port.out.SettlementPersistencePort;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(properties = {"pickong.payment.recovery.initial-delay-ms=3600000", "pickong.settlement.zone=UTC"})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class PaymentHttpIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PaymentRecoveryUseCase recovery;
    @Autowired
    PaymentUseCase payments;
    @Autowired
    PaymentPersistencePort paymentRows;
    @Autowired
    PaymentApprovalSteps approvalSteps;
    @Autowired
    PlatformTransactionManager transactionManager;
    @Autowired
    PurchaseQueryUseCase purchaseQueries;
    @Autowired
    PurchaseRefundUseCase purchaseRefunds;

    @MockitoBean
    PaymentGatewayPort gateway;
    @MockitoSpyBean
    CollectionVersionPersistencePort versions;
    @Autowired
    RefundRecoveryUseCase refundRecovery;
    @Autowired
    SettlementCloseUseCase settlementClose;
    @Autowired SettlementAutoCloseUseCase settlementAutoClose;
    @Autowired SettlementTransitionUseCase transitions;
    @Autowired PayoutAccountUseCase payoutAccounts;
    @MockitoSpyBean
    SettlementPersistencePort settlementRows;
    @MockitoSpyBean
    RefundPersistencePort refundRows;
    @MockitoSpyBean
    AdminActionLogUseCase adminLogs;

    private long seller;
    private long buyer;
    private final List<Long> grades = new ArrayList<>();
    private final List<Long> admins = new ArrayList<>();

    @BeforeEach
    void setUp() {
        seller = user();
        buyer = user();
        when(gateway.approve(anyString(), anyString(), anyInt())).thenAnswer(invocation -> {
            String orderId = invocation.getArgument(0);
            String paymentKey = invocation.getArgument(1);
            assertThat(jdbc.queryForObject("SELECT status FROM payments WHERE order_id = ?", String.class, orderId))
                    .isEqualTo("APPROVING");
            assertThat(jdbc.queryForObject("SELECT payment_key FROM payments WHERE order_id = ?", String.class, orderId))
                    .isEqualTo(paymentKey);
            // 구매 시각이 승인 시각이 되므로 지금 시각을 씀. 날짜를 고정하면 환불 기간(168시간)이 지나 환불 테스트가 깨짐
            return GatewayApproval.succeeded(paymentKey, orderId, invocation.getArgument(2),
                    OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS), "CARD");
        });
        when(gateway.cancel(anyString(), anyString(), anyInt(), anyString())).thenReturn(GatewayCancellation.succeeded());
    }

    @AfterEach
    void cleanup() {
        if (seller == 0) {
            return;
        }
        jdbc.update("""
                DELETE FROM settlement_cancellation_adjustments WHERE purchase_id IN
                    (SELECT id FROM collection_purchases WHERE seller_id = ?)
                """, seller);
        jdbc.update("DELETE FROM collection_purchases WHERE user_id IN (?, ?) OR seller_id IN (?, ?)", seller, buyer, seller, buyer);
        jdbc.execute("ALTER TABLE settlement_events DISABLE TRIGGER settlement_events_append_only");
        try {
            jdbc.update("DELETE FROM settlement_events WHERE settlement_id IN (SELECT id FROM creator_settlements WHERE creator_id = ?)", seller);
        } finally {
            jdbc.execute("ALTER TABLE settlement_events ENABLE TRIGGER settlement_events_append_only");
        }
        jdbc.update("DELETE FROM payout_accounts WHERE user_id IN (?, ?)", seller, buyer);
        jdbc.update("DELETE FROM creator_settlements WHERE creator_id = ?", seller);
        jdbc.update("DELETE FROM refunds WHERE requested_by IN (?, ?)", seller, buyer);
        jdbc.update("DELETE FROM payments WHERE user_id IN (?, ?)", seller, buyer);
        jdbc.execute("ALTER TABLE collection_version_places DISABLE TRIGGER collection_immutable_version_places");
        jdbc.execute("ALTER TABLE collection_versions DISABLE TRIGGER collection_immutable_versions");
        try {
            jdbc.update("DELETE FROM collection_version_places WHERE version_id IN (SELECT id FROM collection_versions WHERE collection_id IN (SELECT id FROM collections WHERE owner_id IN (?, ?)))", seller, buyer);
            jdbc.update("DELETE FROM collection_versions WHERE collection_id IN (SELECT id FROM collections WHERE owner_id IN (?, ?))", seller, buyer);
        } finally {
            jdbc.execute("ALTER TABLE collection_version_places ENABLE TRIGGER collection_immutable_version_places");
            jdbc.execute("ALTER TABLE collection_versions ENABLE TRIGGER collection_immutable_versions");
        }
        List<Long> places = jdbc.queryForList("""
                SELECT place_id FROM collection_places WHERE collection_id IN (SELECT id FROM collections WHERE owner_id IN (?, ?))
                UNION SELECT place_id FROM saved_places WHERE user_id IN (?, ?)
                """, Long.class, seller, buyer, seller, buyer);
        jdbc.update("DELETE FROM collection_places WHERE collection_id IN (SELECT id FROM collections WHERE owner_id IN (?, ?))", seller, buyer);
        jdbc.update("DELETE FROM collections WHERE owner_id IN (?, ?)", seller, buyer);
        jdbc.update("DELETE FROM saved_places WHERE user_id IN (?, ?)", seller, buyer);
        places.forEach(id -> jdbc.update("DELETE FROM places WHERE id = ?", id));
        jdbc.update("DELETE FROM creators WHERE user_id IN (?, ?)", seller, buyer);
        jdbc.update("DELETE FROM creator_applications WHERE user_id IN (?, ?)", seller, buyer);
        grades.forEach(id -> jdbc.update("DELETE FROM creator_grades WHERE id = ?", id));
        admins.forEach(id -> {
            jdbc.update("DELETE FROM admin_action_logs WHERE admin_id = ?", id);
            jdbc.update("DELETE FROM admins WHERE id = ?", id);
        });
        jdbc.update("DELETE FROM user_terms_agreements WHERE user_id IN (?, ?)", seller, buyer);
        jdbc.update("DELETE FROM users WHERE id IN (?, ?)", seller, buyer);
    }

    @Test
    void approvesAPaymentAndGrantsThePurchase() throws Exception {
        approveCreator(seller, true);
        String collectionId = onSaleCollection(seller);
        String body = mvc.perform(post("/api/v1/payments/prepare").servletPath("/api/v1").with(csrf())
                        .with(authentication(member(buyer))).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"purpose\":\"COLLECTION\",\"targetId\":\"" + collectionId + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.amount").value(500))
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.purchaseId").value(nullValue()))
                .andExpect(jsonPath("$.targetId").value(collectionId))
                .andReturn().getResponse().getContentAsString();
        String orderId = JsonPath.read(body, "$.orderId");

        String approved = mvc.perform(post("/api/v1/payments/confirm").servletPath("/api/v1").with(csrf())
                        .with(authentication(member(buyer))).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\",\"paymentKey\":\"pay-key\",\"amount\":500}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.paymentKey").value("pay-key"))
                .andReturn().getResponse().getContentAsString();
        String replay = mvc.perform(post("/api/v1/payments/confirm").servletPath("/api/v1").with(csrf())
                        .with(authentication(member(buyer))).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\",\"paymentKey\":\"pay-key\",\"amount\":500}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andReturn().getResponse().getContentAsString();
        verify(gateway, times(1)).approve(anyString(), anyString(), anyInt());

        Long paymentId = jdbc.queryForObject("SELECT id FROM payments WHERE order_id = ?", Long.class, orderId);
        Long purchaseId = jdbc.queryForObject("SELECT id FROM collection_purchases WHERE payment_id = ?", Long.class, paymentId);
        assertThat(((Number) JsonPath.read(approved, "$.purchaseId")).longValue()).isEqualTo(purchaseId);
        assertThat(((Number) JsonPath.read(replay, "$.purchaseId")).longValue()).isEqualTo(purchaseId);
        assertThat(jdbc.queryForObject("""
                SELECT seller_id FROM collection_purchases WHERE payment_id = ?
                """, Long.class, paymentId)).isEqualTo(seller);
        assertThat(jdbc.queryForObject("SELECT collection_version_id FROM collection_purchases WHERE payment_id = ?",
                Long.class, paymentId)).isNotNull();
        assertThat(jdbc.queryForObject("SELECT fee_rate FROM collection_purchases WHERE payment_id = ?",
                java.math.BigDecimal.class, paymentId)).isEqualByComparingTo("0.10");
        assertThat(jdbc.queryForObject("SELECT fee_amount FROM collection_purchases WHERE payment_id = ?",
                Integer.class, paymentId)).isEqualTo(50);
        assertThat(firstViewedAt(purchaseId)).isNull();
        assertThat(jdbc.queryForObject("SELECT pg_raw_response FROM payments WHERE id = ?", String.class, paymentId)).isNull();

        mvc.perform(get("/api/v1/me/payments").servletPath("/api/v1").with(authentication(member(buyer))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].orderId").value(orderId));
        mvc.perform(post("/api/v1/payments/confirm").servletPath("/api/v1").with(csrf())
                        .with(authentication(member(seller))).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\",\"paymentKey\":\"pay-key\",\"amount\":500}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PAYMENT_OWNER_MISMATCH"));
    }

    @Test
    void rejectsInvalidPrepareConfirmAndRefundReviewInputs() throws Exception {
        mvc.perform(post("/api/v1/payments/prepare").servletPath("/api/v1").with(csrf())
                        .with(authentication(member(buyer))).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetId\":\"collection-1\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("결제 목적은 필수입니다."));
        mvc.perform(post("/api/v1/payments/prepare").servletPath("/api/v1").with(csrf())
                        .with(authentication(member(buyer))).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"purpose\":\"COLLECTION\",\"targetId\":\" \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("결제 대상은 필수입니다."));
        mvc.perform(post("/api/v1/payments/prepare").servletPath("/api/v1").with(csrf())
                        .with(authentication(member(buyer))).contentType(MediaType.APPLICATION_JSON)
                        .content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
        mvc.perform(post("/api/v1/payments/prepare").servletPath("/api/v1").with(csrf())
                        .with(authentication(member(buyer))).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"purpose\":\"NONE\",\"targetId\":\"collection-1\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));

        mvc.perform(post("/api/v1/payments/confirm").servletPath("/api/v1").with(csrf())
                        .with(authentication(member(buyer))).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"paymentKey\":\"pay-key\",\"amount\":500}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("주문 번호는 필수입니다."));
        mvc.perform(post("/api/v1/payments/confirm").servletPath("/api/v1").with(csrf())
                        .with(authentication(member(buyer))).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"order-1\",\"amount\":500}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("결제 키는 필수입니다."));
        mvc.perform(post("/api/v1/payments/confirm").servletPath("/api/v1").with(csrf())
                        .with(authentication(member(buyer))).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"order-1\",\"paymentKey\":\"pay-key\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("결제 금액은 필수입니다."));
        mvc.perform(post("/api/v1/payments/confirm").servletPath("/api/v1").with(csrf())
                        .with(authentication(member(buyer))).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"order-1\",\"paymentKey\":\"pay-key\",\"amount\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("결제 금액은 1 이상이어야 합니다."));
        mvc.perform(post("/api/v1/payments/confirm").servletPath("/api/v1").with(csrf())
                        .with(authentication(member(buyer))).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"order-1\",\"paymentKey\":\"pay-key\",\"amount\":\"x\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));

        var item = newRefund();
        mvc.perform(get("/api/v1/admin/refunds").servletPath("/api/v1").session(adminSession()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(Long.toString(item.purchaseId())));
        mvc.perform(get("/api/v1/admin/refunds").servletPath("/api/v1").param("status", "NONE").session(adminSession()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
        mvc.perform(post("/api/v1/admin/refunds/" + item.purchaseId()).servletPath("/api/v1").with(csrf())
                        .session(adminSession()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rejectReason\":\"사유\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("승인 여부는 필수입니다."));
        mvc.perform(post("/api/v1/admin/refunds/" + item.purchaseId()).servletPath("/api/v1").with(csrf())
                        .session(adminSession()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"approve\":false,\"rejectReason\":\"" + "가".repeat(301) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("거절 사유는 300자 이하여야 합니다."));
        mvc.perform(post("/api/v1/admin/refunds/" + item.purchaseId()).servletPath("/api/v1").with(csrf())
                        .session(adminSession()).contentType(MediaType.APPLICATION_JSON)
                        .content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
        assertThat(refundStatus(item)).isEqualTo("REQUESTED");
    }

    @Test
    void rejectsPrepareAndDoesNotCreateAPurchaseWhenTheSaleIsNotAllowed() throws Exception {
        approveCreator(seller, true);
        String draft = collectionId(create(seller, "{\"title\":\"draft\",\"visibility\":\"PUBLIC\",\"price\":500}"));
        mvc.perform(post("/api/v1/payments/prepare").servletPath("/api/v1").with(csrf())
                        .with(authentication(member(buyer))).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"purpose\":\"COLLECTION\",\"targetId\":\"" + draft + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COLLECTION_NOT_ON_SALE"));

        jdbc.update("UPDATE creators SET grade_id = NULL WHERE user_id = ?", seller);
        String ungraded = onSaleCollection(seller);
        mvc.perform(post("/api/v1/payments/prepare").servletPath("/api/v1").with(csrf())
                        .with(authentication(member(buyer))).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"purpose\":\"COLLECTION\",\"targetId\":\"" + ungraded + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CREATOR_FEE_RATE_UNAVAILABLE"));

        mvc.perform(post("/api/v1/payments/prepare").servletPath("/api/v1").with(csrf())
                        .with(authentication(member(seller))).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"purpose\":\"COLLECTION\",\"targetId\":\"" + draft + "\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SELF_COLLECTION_PURCHASE"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM collection_purchases WHERE user_id = ?", Integer.class, buyer))
                .isZero();
    }

    @Test
    void rejectsNewPurchaseWhenAnAdminHidesOrBlocksTheCollection() throws Exception {
        approveCreator(seller, true);
        String collectionId = onSaleCollection(seller);
        String target = "{\"purpose\":\"COLLECTION\",\"targetId\":\"" + collectionId + "\"}";

        jdbc.update("UPDATE collections SET hidden_at = CURRENT_TIMESTAMP, sale_enabled = FALSE WHERE public_id = ?::uuid",
                collectionId);
        mvc.perform(post("/api/v1/payments/prepare").servletPath("/api/v1").with(csrf())
                        .with(authentication(member(buyer))).contentType(MediaType.APPLICATION_JSON).content(target))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COLLECTION_NOT_ON_SALE"));

        jdbc.update("UPDATE collections SET hidden_at = NULL, sale_blocked_at = CURRENT_TIMESTAMP WHERE public_id = ?::uuid",
                collectionId);
        mvc.perform(post("/api/v1/payments/prepare").servletPath("/api/v1").with(csrf())
                        .with(authentication(member(buyer))).contentType(MediaType.APPLICATION_JSON).content(target))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COLLECTION_NOT_ON_SALE"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM collection_purchases WHERE user_id = ?", Integer.class, buyer))
                .isZero();
    }

    @Test
    void rejectsAMismatchedAmountBeforeApprovalAndRollsBackAGrantFailure() throws Exception {
        approveCreator(seller, true);
        String collectionId = onSaleCollection(seller);
        String orderId = prepare(collectionId);
        mvc.perform(post("/api/v1/payments/confirm").servletPath("/api/v1").with(csrf())
                        .with(authentication(member(buyer))).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\",\"paymentKey\":\"pay-key\",\"amount\":900}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYMENT_AMOUNT_MISMATCH"));
        assertThat(jdbc.queryForObject("SELECT status FROM payments WHERE order_id = ?", String.class, orderId)).isEqualTo("READY");
        verify(gateway, times(0)).approve(anyString(), anyString(), anyInt());

        // 승인 뒤 권한 부여(버전 저장)가 실패하는 경우. 빈 좌표는 이제 DB가 거절하므로(V202612080020) 저장 실패를 직접 일으킵니다.
        doThrow(new BusinessException(CollectionErrorCode.COLLECTION_SNAPSHOT_LOCATION_INVALID))
                .when(AopTestUtils.<CollectionVersionPersistencePort>getUltimateTargetObject(versions))
                .insert(org.mockito.ArgumentMatchers.any());
        mvc.perform(post("/api/v1/payments/confirm").servletPath("/api/v1").with(csrf())
                        .with(authentication(member(buyer))).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\",\"paymentKey\":\"pay-key\",\"amount\":500}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COLLECTION_SNAPSHOT_LOCATION_INVALID"))
                .andExpect(jsonPath("$.purchaseId").doesNotExist());
        assertThat(jdbc.queryForObject("SELECT status FROM payments WHERE order_id = ?", String.class, orderId)).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM collection_purchases WHERE user_id = ?", Integer.class, buyer))
                .isZero();
        verify(gateway, times(1)).cancel(anyString(), anyString(), anyInt(), anyString());
    }

    @Test
    void keepsTheFirstPaymentKeyWhenApprovalIsUnknown() throws Exception {
        doReturn(GatewayApproval.unknown()).when(gateway).approve(anyString(), anyString(), anyInt());
        approveCreator(seller, true);
        String orderId = prepare(onSaleCollection(seller));
        String first = "{\"orderId\":\"" + orderId + "\",\"paymentKey\":\"pay-first\",\"amount\":500}";
        mvc.perform(post("/api/v1/payments/confirm").servletPath("/api/v1").with(csrf())
                        .with(authentication(member(buyer))).contentType(MediaType.APPLICATION_JSON).content(first))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYMENT_RESULT_UNKNOWN"));
        assertThat(jdbc.queryForObject("SELECT status FROM payments WHERE order_id = ?", String.class, orderId)).isEqualTo("APPROVING");
        assertThat(jdbc.queryForObject("SELECT payment_key FROM payments WHERE order_id = ?", String.class, orderId)).isEqualTo("pay-first");

        String second = "{\"orderId\":\"" + orderId + "\",\"paymentKey\":\"pay-second\",\"amount\":500}";
        mvc.perform(post("/api/v1/payments/confirm").servletPath("/api/v1").with(csrf())
                        .with(authentication(member(buyer))).contentType(MediaType.APPLICATION_JSON).content(second))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYMENT_IN_PROGRESS"));
        assertThat(jdbc.queryForObject("SELECT payment_key FROM payments WHERE order_id = ?", String.class, orderId)).isEqualTo("pay-first");
        verify(gateway, times(1)).approve(orderId, "pay-first", 500);
    }

    @Test
    void recoversAnApprovingPaymentFromASignedWebhookAndIgnoresABadSignature() throws Exception {
        doReturn(GatewayApproval.unknown()).when(gateway).approve(anyString(), anyString(), anyInt());
        approveCreator(seller, true);
        String orderId = prepare(onSaleCollection(seller));
        mvc.perform(post("/api/v1/payments/confirm").servletPath("/api/v1").with(csrf())
                        .with(authentication(member(buyer))).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\",\"paymentKey\":\"pay-first\",\"amount\":500}"))
                .andExpect(status().isConflict());

        byte[] body = ("{\"eventType\":\"PAYMENT_STATUS_CHANGED\",\"data\":{\"orderId\":\"" + orderId
                + "\",\"paymentKey\":\"pay-first\",\"status\":\"DONE\",\"totalAmount\":1}}").getBytes(StandardCharsets.UTF_8);
        mvc.perform(post("/api/v1/payments/toss/webhook").servletPath("/api/v1")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("SELECT status FROM payments WHERE order_id = ?", String.class, orderId))
                .isEqualTo("APPROVING");

        doReturn(GatewayInquiry.found("DONE", "pay-first", orderId, 500, 500,
                OffsetDateTime.parse("2026-12-04T12:00:00Z"), "카드")).when(gateway).inquireByPaymentKey("pay-first");
        postWebhook(body).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT status FROM payments WHERE order_id = ?", String.class, orderId))
                .isEqualTo("APPROVED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM collection_purchases WHERE user_id = ?", Integer.class, buyer))
                .isEqualTo(1);
        postWebhook(body).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM collection_purchases WHERE user_id = ?", Integer.class, buyer))
                .isEqualTo(1);
    }

    @Test
    void concurrentSignedWebhooksGrantOnePurchase() throws Exception {
        doReturn(GatewayApproval.unknown()).when(gateway).approve(anyString(), anyString(), anyInt());
        approveCreator(seller, true);
        String orderId = prepare(onSaleCollection(seller));
        mvc.perform(post("/api/v1/payments/confirm").servletPath("/api/v1").with(csrf())
                        .with(authentication(member(buyer))).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\",\"paymentKey\":\"pay-first\",\"amount\":500}"))
                .andExpect(status().isConflict());
        doReturn(GatewayInquiry.found("DONE", "pay-first", orderId, 500, 500,
                OffsetDateTime.parse("2026-12-04T12:00:00Z"), "카드")).when(gateway).inquireByPaymentKey("pay-first");
        byte[] body = ("{\"eventType\":\"PAYMENT_STATUS_CHANGED\",\"data\":{\"orderId\":\"" + orderId
                + "\",\"paymentKey\":\"pay-first\"}}").getBytes(StandardCharsets.UTF_8);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<?> first = pool.submit(() -> postWhenReleased(start, body));
            Future<?> second = pool.submit(() -> postWhenReleased(start, body));
            start.countDown();
            first.get();
            second.get();
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("SELECT status FROM payments WHERE order_id = ?", String.class, orderId))
                .isEqualTo("APPROVED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM collection_purchases WHERE user_id = ?", Integer.class, buyer))
                .isEqualTo(1);
        verify(gateway, never()).cancel(anyString(), anyString(), anyInt(), anyString());
    }

    @Test
    void recordsUncertainCompensationAfterRollbackAndRecoversTheNextOrder() throws Exception {
        approveCreator(seller, true);
        String collection = onSaleCollection(seller);
        String first = startPending(collection, "pay-first");
        String existing = approve(collection);
        String second = startPending(onSaleCollection(seller), "pay-second");
        inquiryDone(first, "pay-first");
        inquiryDone(second, "pay-second");
        doAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            assertThat(paymentRows.findByOrderId(first).orElseThrow().getStatus().name()).isEqualTo("APPROVING");
            return GatewayCancellation.unknown("TIMEOUT");
        }).when(gateway).cancel("pay-first", first, 500, "GRANT_FAILED");
        OffsetDateTime cutoff = OffsetDateTime.now().minusMinutes(2);
        agePayment(first, cutoff.minusMinutes(2));
        agePayment(second, cutoff.minusMinutes(1));
        assertThat(paymentRows.findApprovingOrderIds(cutoff, 1)).containsExactly(first);

        assertThat(recovery.recoverApproving()).isEqualTo(1);

        var unresolved = paymentRows.findByOrderId(first).orElseThrow();
        assertThat(unresolved.getStatus().name()).isEqualTo("APPROVING");
        assertThat(unresolved.getFailedCode()).isEqualTo("GRANT_FAILED");
        assertThat(unresolved.getFailedMessage()).isNotBlank();
        assertThat(unresolved.getUpdatedAt()).isAfter(cutoff);
        assertThat(paymentRows.findApprovingOrderIds(cutoff, 1)).isEmpty();
        assertThat(paymentRows.findByOrderId(second).orElseThrow().getStatus().name()).isEqualTo("APPROVED");
        assertThat(purchaseCount(first)).isZero();
        assertThat(purchaseCount(existing)).isEqualTo(1);
        assertThat(purchaseCount(second)).isEqualTo(1);

        recovery.recoverApproving();
        verify(gateway, times(1)).cancel("pay-first", first, 500, "GRANT_FAILED");
        verify(gateway, times(1)).inquireByPaymentKey("pay-second");
        clearInvocations(gateway);

        agePayment(first, cutoff.minusMinutes(2));
        recovery.recoverApproving();
        var retry = inOrder(gateway);
        retry.verify(gateway).inquireByPaymentKey("pay-first");
        retry.verify(gateway).cancel("pay-first", first, 500, "GRANT_FAILED");

        doReturn(GatewayInquiry.found("CANCELED", "pay-first", first, 500, 0, null, null))
                .when(gateway).inquireByPaymentKey("pay-first");
        agePayment(first, cutoff.minusMinutes(2));
        assertThat(recovery.recoverApproving()).isEqualTo(1);
        assertThat(paymentRows.findByOrderId(first).orElseThrow().getStatus().name()).isEqualTo("FAILED");
        assertThat(purchaseCount(existing)).isEqualTo(1);
        verify(gateway, times(1)).cancel("pay-first", first, 500, "GRANT_FAILED");
    }

    @Test
    void confirmAndWebhookCannotGrantWhileRecoveryHasClaimedCompensation() throws Exception {
        approveCreator(seller, true);
        String collection = onSaleCollection(seller);
        String order = prepare(collection);
        String key = "pay-race";
        CountDownLatch confirming = new CountDownLatch(1);
        CountDownLatch releaseApproval = new CountDownLatch(1);
        CountDownLatch canceling = new CountDownLatch(1);
        CountDownLatch releaseCancel = new CountDownLatch(1);
        doAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            confirming.countDown();
            assertThat(releaseApproval.await(15, TimeUnit.SECONDS)).isTrue();
            return GatewayApproval.succeeded(key, order, 500, OffsetDateTime.now(), "CARD");
        }).when(gateway).approve(order, key, 500);
        inquiryDone(order, key);
        doAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            canceling.countDown();
            assertThat(releaseCancel.await(15, TimeUnit.SECONDS)).isTrue();
            return GatewayCancellation.succeeded();
        }).when(gateway).cancel(key, order, 500, "GRANT_FAILED");

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> confirmingOrder = pool.submit(() -> assertThatThrownBy(() -> payments.confirm(buyer, order, key, 500))
                    .isInstanceOfSatisfying(BusinessException.class, exception ->
                            assertThat(exception.getErrorCode()).isEqualTo(PaymentErrorCode.PAYMENT_IN_PROGRESS)));
            assertThat(confirming.await(10, TimeUnit.SECONDS)).isTrue();
            jdbc.update("UPDATE collections SET sale_enabled=false WHERE public_id=?::uuid", collection);
            agePayment(order, OffsetDateTime.now().minusMinutes(5));
            Future<Integer> recoveringOrder = pool.submit(recovery::recoverApproving);
            assertThat(canceling.await(10, TimeUnit.SECONDS)).isTrue();

            jdbc.update("UPDATE collections SET sale_enabled=true WHERE public_id=?::uuid", collection);
            releaseApproval.countDown();
            confirmingOrder.get(10, TimeUnit.SECONDS);
            postWebhook(webhookEvent(order, key)).andExpect(status().isOk());
            assertThat(purchaseCount(order)).isZero();
            assertThat(paymentRows.findByOrderId(order).orElseThrow().getFailedCode()).isEqualTo("GRANT_FAILED");

            releaseCancel.countDown();
            recoveringOrder.get(10, TimeUnit.SECONDS);
            assertThat(paymentRows.findByOrderId(order).orElseThrow().getStatus().name()).isEqualTo("FAILED");
            verify(gateway, times(1)).cancel(key, order, 500, "GRANT_FAILED");
        } finally {
            releaseApproval.countDown();
            releaseCancel.countDown();
            pool.shutdownNow();
            pool.awaitTermination(15, TimeUnit.SECONDS);
        }
    }

    @Test
    void keepsApprovingWhenWebhookInquiryFailsAndFailsWhenTossAborted() throws Exception {
        doReturn(GatewayApproval.unknown()).when(gateway).approve(anyString(), anyString(), anyInt());
        approveCreator(seller, true);
        String orderId = prepare(onSaleCollection(seller));
        mvc.perform(post("/api/v1/payments/confirm").servletPath("/api/v1").with(csrf())
                        .with(authentication(member(buyer))).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\",\"paymentKey\":\"pay-first\",\"amount\":500}"))
                .andExpect(status().isConflict());
        byte[] body = ("{\"eventType\":\"PAYMENT_STATUS_CHANGED\",\"data\":{\"orderId\":\"" + orderId
                + "\",\"paymentKey\":\"pay-first\"}}").getBytes(StandardCharsets.UTF_8);
        doReturn(GatewayInquiry.unknown("TOSS_UNREACHABLE")).when(gateway).inquireByPaymentKey("pay-first");
        postWebhook(body).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT status FROM payments WHERE order_id = ?", String.class, orderId))
                .isEqualTo("APPROVING");

        doReturn(GatewayInquiry.found("ABORTED", "pay-first", orderId, 500, 0, null, null))
                .when(gateway).inquireByPaymentKey("pay-first");
        assertThat(recovery.recoverApproving()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM payments WHERE order_id = ?", String.class, orderId))
                .isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM collection_purchases WHERE user_id = ?", Integer.class, buyer))
                .isZero();
    }

    @Test
    void hidesPaidPlacesUntilTheFirstOfTwoConcurrentOpensCommits() throws Exception {
        approveCreator(seller, true);
        long purchaseId = purchaseIdFor(approve(onSaleCollection(seller)));
        String path = "/api/v1/me/purchases/" + purchaseId + "/snapshot";

        mvc.perform(get(path).servletPath("/api/v1").with(authentication(member(buyer))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.firstViewedAt").value(nullValue()))
                .andExpect(jsonPath("$.placeCount").value(3))
                .andExpect(jsonPath("$.places").doesNotHaveJsonPath());
        assertThat(firstViewedAt(purchaseId)).isNull();

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            Callable<ResultActions> open = () -> {
                ready.countDown();
                assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
                return openSnapshot(purchaseId);
            };
            var first = threads.submit(open);
            var second = threads.submit(open);
            boolean bothReady = ready.await(10, TimeUnit.SECONDS);
            start.countDown();
            assertThat(bothReady).isTrue();
            String firstBody = first.get(10, TimeUnit.SECONDS)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.places.length()").value(3))
                    .andReturn().getResponse().getContentAsString();
            String viewedAt = JsonPath.read(firstBody, "$.firstViewedAt");
            assertThat(viewedAt).isNotBlank();
            second.get(10, TimeUnit.SECONDS)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.places.length()").value(3))
                    .andExpect(jsonPath("$.firstViewedAt").value(viewedAt));
            assertThat(firstViewedAt(purchaseId)).isEqualTo(OffsetDateTime.parse(viewedAt));
            mvc.perform(get(path).servletPath("/api/v1").with(authentication(member(buyer))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.places.length()").value(3))
                    .andExpect(jsonPath("$.firstViewedAt").value(viewedAt));
        }
    }

    @Test
    void rollsBackTheFirstViewWhenTheSnapshotCannotBeLoaded() throws Exception {
        approveCreator(seller, true);
        long purchaseId = purchaseIdFor(approve(onSaleCollection(seller)));
        long versionId = jdbc.queryForObject(
                "SELECT collection_version_id FROM collection_purchases WHERE id = ?", Long.class, purchaseId);
        doAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            assertThat(firstViewedAt(purchaseId)).isNotNull();
            return Optional.empty();
        }).when(versions).findById(versionId);

        openSnapshot(purchaseId).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PURCHASE_NOT_FOUND"))
                .andExpect(jsonPath("$.places").doesNotHaveJsonPath());
        assertThat(firstViewedAt(purchaseId)).isNull();
    }

    @Test
    void openWaitsForAnInFlightFullCancelAndCannotReturnRevokedContent() throws Exception {
        approveCreator(seller, true);
        String orderId = approve(onSaleCollection(seller));
        long purchaseId = purchaseIdFor(orderId);
        GatewayInquiry canceled = GatewayInquiry.found("CANCELED", "pay-" + orderId, orderId, 500, 0, null, "카드");
        try (ExecutorService threads = Executors.newSingleThreadExecutor()) {
            Future<ResultActions> open = new TransactionTemplate(transactionManager).execute(transaction -> {
                approvalSteps.applyInquiry(orderId, canceled);
                assertThat(jdbc.queryForObject("SELECT status FROM collection_purchases WHERE id = ?",
                        String.class, purchaseId)).isEqualTo("REFUNDED");
                int cancellationPid = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
                Future<ResultActions> attempt = threads.submit(() -> openSnapshot(purchaseId));
                awaitPurchaseLockWait(cancellationPid);
                return attempt;
            });

            open.get(10, TimeUnit.SECONDS).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("PURCHASE_SNAPSHOT_CLOSED"))
                    .andExpect(jsonPath("$.places").doesNotHaveJsonPath());
            assertThat(firstViewedAt(purchaseId)).isNull();
        }
    }

    @Test
    void fullCancelPreservesTheFirstViewWhenOpeningWinsThePurchaseLock() throws Exception {
        approveCreator(seller, true);
        String orderId = approve(onSaleCollection(seller));
        long purchaseId = purchaseIdFor(orderId);
        GatewayInquiry canceled = GatewayInquiry.found("CANCELED", "pay-" + orderId, orderId, 500, 0, null, "카드");
        try (ExecutorService threads = Executors.newSingleThreadExecutor()) {
            var opened = new TransactionTemplate(transactionManager).execute(transaction -> {
                var snapshot = purchaseQueries.openSnapshot(buyer, purchaseId);
                assertThat(snapshot.places()).hasSize(3);
                int openingPid = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
                var revoke = threads.submit(() -> approvalSteps.applyInquiry(orderId, canceled));
                awaitPurchaseLockWait(openingPid);
                return Map.entry(snapshot.firstViewedAt(), revoke);
            });

            opened.getValue().get(10, TimeUnit.SECONDS);
            assertThat(jdbc.queryForObject("SELECT status FROM collection_purchases WHERE id = ?",
                    String.class, purchaseId)).isEqualTo("REFUNDED");
            assertThat(firstViewedAt(purchaseId)).isEqualTo(opened.getKey());
            openSnapshot(purchaseId).andExpect(status().isForbidden());
        }
    }

    @Test
    void revokesThePurchaseOnlyAfterAFullCancelIsConfirmed() throws Exception {
        approveCreator(seller, true);
        String orderId = approve(onSaleCollection(seller));
        String paymentKey = "pay-" + orderId;
        doReturn(GatewayInquiry.found("CANCELED", paymentKey, orderId, 500, 200, null, "카드"))
                .when(gateway).inquireByPaymentKey(paymentKey);
        byte[] body = ("{\"eventType\":\"PAYMENT_STATUS_CHANGED\",\"data\":{\"orderId\":\"" + orderId
                + "\",\"paymentKey\":\"" + paymentKey + "\",\"status\":\"CANCELED\"}}").getBytes(StandardCharsets.UTF_8);
        postWebhook(body).andExpect(status().isOk());
        assertThat(jdbc.queryForObject(
                "SELECT status FROM collection_purchases WHERE user_id = ?", String.class, buyer)).isEqualTo("ACTIVE");

        doReturn(GatewayInquiry.found("CANCELED", paymentKey, orderId, 500, 0, null, "카드"))
                .when(gateway).inquireByPaymentKey(paymentKey);
        postWebhook(body).andExpect(status().isOk());
        assertThat(jdbc.queryForObject(
                "SELECT status FROM collection_purchases WHERE user_id = ?", String.class, buyer)).isEqualTo("REFUNDED");
        postWebhook(body).andExpect(status().isOk());
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM collection_purchases WHERE user_id = ? AND status = 'REFUNDED'", Integer.class, buyer))
                .isEqualTo(1);
    }

    @Test
    void listsEveryPaymentWhenOneCollectionIsDeleted() throws Exception {
        approveCreator(seller, true);
        String deleted = onSaleCollection(seller);
        String kept = onSaleCollection(seller);
        String deletedOrder = approve(deleted);
        String keptOrder = approve(kept);
        jdbc.update("UPDATE collections SET deleted_at = now() WHERE public_id = ?::uuid", deleted);

        mvc.perform(get("/api/v1/me/payments").servletPath("/api/v1").with(authentication(member(buyer))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.orderId=='" + deletedOrder + "')].targetId", hasItem(deleted)))
                .andExpect(jsonPath("$[?(@.orderId=='" + deletedOrder + "')].status", hasItem("APPROVED")))
                .andExpect(jsonPath("$[?(@.orderId=='" + deletedOrder + "')].amount", hasItem(500)))
                .andExpect(jsonPath("$[?(@.orderId=='" + keptOrder + "')].targetId", hasItem(kept)))
                .andExpect(jsonPath("$[?(@.orderId=='" + keptOrder + "')].purchaseId", hasItem(notNullValue())));
        mvc.perform(get("/api/v1/me/payments").servletPath("/api/v1").with(authentication(member(seller))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
    }

    private String prepare(String collectionId) throws Exception {
        String body = mvc.perform(post("/api/v1/payments/prepare").servletPath("/api/v1").with(csrf())
                        .with(authentication(member(buyer))).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"purpose\":\"COLLECTION\",\"targetId\":\"" + collectionId + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.orderId");
    }

    private String startPending(String collectionId, String key) throws Exception {
        String order = prepare(collectionId);
        doReturn(GatewayApproval.unknown()).when(gateway).approve(order, key, 500);
        assertThatThrownBy(() -> payments.confirm(buyer, order, key, 500))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(PaymentErrorCode.PAYMENT_RESULT_UNKNOWN));
        return order;
    }

    private void inquiryDone(String order, String key) {
        doAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return GatewayInquiry.found("DONE", key, order, 500, 500, OffsetDateTime.now(), "CARD");
        }).when(gateway).inquireByPaymentKey(key);
    }

    private void agePayment(String order, OffsetDateTime time) {
        jdbc.update("UPDATE payments SET updated_at=? WHERE order_id=?", time, order);
    }

    private int purchaseCount(String order) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM collection_purchases cp JOIN payments p ON p.id=cp.payment_id
                WHERE p.order_id=? AND cp.status='ACTIVE'
                """, Integer.class, order);
    }

    private long purchaseIdFor(String orderId) {
        return jdbc.queryForObject("""
                SELECT cp.id FROM collection_purchases cp JOIN payments p ON p.id = cp.payment_id
                WHERE p.order_id = ?
                """, Long.class, orderId);
    }

    private OffsetDateTime firstViewedAt(long purchaseId) {
        return jdbc.queryForObject("SELECT first_viewed_at FROM collection_purchases WHERE id = ?",
                OffsetDateTime.class, purchaseId);
    }

    @Test
    void concurrentRefundRequestsCreateOneRecord() throws Exception {
        long purchaseId = createRefundablePurchase();
        try (ExecutorService threads = Executors.newSingleThreadExecutor()) {
            Future<ResultActions> duplicate = new TransactionTemplate(transactionManager).execute(transaction -> {
                purchaseRefunds.request(buyer, purchaseId, "DUPLICATE", "");
                int requestingPid = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
                var attempt = threads.submit(() -> requestRefund(purchaseId));
                awaitPurchaseLockWait(requestingPid);
                return attempt;
            });
            duplicate.get(10, TimeUnit.SECONDS).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("REFUND_BLOCKED"));
            assertThat(refundCount(purchaseId)).isEqualTo(1);
        }
    }

    @Test
    void openWaitsForRefundRequestAndCannotRecordAView() throws Exception {
        long purchaseId = createRefundablePurchase();
        try (ExecutorService threads = Executors.newSingleThreadExecutor()) {
            Future<ResultActions> opening = new TransactionTemplate(transactionManager).execute(transaction -> {
                purchaseRefunds.request(buyer, purchaseId, "DUPLICATE", "");
                int requestingPid = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
                var attempt = threads.submit(() -> openSnapshot(purchaseId));
                awaitPurchaseLockWait(requestingPid);
                return attempt;
            });
            opening.get(10, TimeUnit.SECONDS).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("REFUND_BLOCKED"));
            assertThat(firstViewedAt(purchaseId)).isNull();
        }
    }

    @Test
    void refundWaitsForTheFirstViewAndThenRejectsTheRequest() throws Exception {
        long purchaseId = createRefundablePurchase();
        try (ExecutorService threads = Executors.newSingleThreadExecutor()) {
            Future<ResultActions> requesting = new TransactionTemplate(transactionManager).execute(transaction -> {
                assertThat(purchaseQueries.openSnapshot(buyer, purchaseId).places()).hasSize(3);
                int openingPid = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
                var attempt = threads.submit(() -> requestRefund(purchaseId));
                awaitPurchaseLockWait(openingPid);
                return attempt;
            });
            requesting.get(10, TimeUnit.SECONDS).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("REFUND_BLOCKED"));
            assertThat(refundCount(purchaseId)).isZero();
        }
    }

    @Test
    void rollingBackRefundRequestLeavesThePurchaseOpenable() throws Exception {
        long purchaseId = createRefundablePurchase();
        new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
            purchaseRefunds.request(buyer, purchaseId, "DUPLICATE", "");
            assertThat(refundCount(purchaseId)).isEqualTo(1);
            transaction.setRollbackOnly();
        });
        assertThat(refundCount(purchaseId)).isZero();
        openSnapshot(purchaseId).andExpect(status().isOk());
    }

    @Test
    void adminRefundsRequireAdminSessionAndCsrfAndFilterByState() throws Exception {
        var item = newRefund();
        String path = "/api/v1/admin/refunds";
        mvc.perform(get(path).servletPath("/api/v1")).andExpect(status().isUnauthorized());
        mvc.perform(get(path).servletPath("/api/v1").with(authentication(member(buyer))))
                .andExpect(status().isForbidden());
        mvc.perform(post(path + "/" + item.purchaseId()).servletPath("/api/v1").session(adminSession())
                .contentType(MediaType.APPLICATION_JSON).content("{\"approve\":true}")).andExpect(status().isForbidden());
        listRefunds("PENDING").andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(Long.toString(item.purchaseId())))
                .andExpect(jsonPath("$[0].amount").value(item.amount()))
                .andExpect(jsonPath("$[0].processingStatus").value("REQUESTED"))
                .andExpect(jsonPath("$[0].paymentKey").doesNotHaveJsonPath());
        listRefunds("DONE").andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/v1/admin/stats").servletPath("/api/v1").session(adminSession()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.pendingRefunds").value(1));
    }

    @Test
    void approvesUsingTheSavedRequestTimeAndCompletesPaymentAndPurchaseTogether() throws Exception {
        var item = newRefund();
        jdbc.update("UPDATE collection_purchases SET created_at = now() - interval '8 days' WHERE id = ?", item.purchaseId());
        jdbc.update("UPDATE refunds SET created_at = now() - interval '2 days' WHERE id = ?", item.refundId());
        mockRefundInquiry(item, "DONE", item.amount());
        when(gateway.cancelRefund(item.paymentKey(), item.amount(), item.refundId())).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            assertThat(refundStatus(item)).isEqualTo("PROCESSING");
            assertThat(auditCount(item)).isEqualTo(1);
            return inquiry(item, "CANCELED", 0);
        });
        review(item, true, "").andExpect(status().isOk()).andExpect(jsonPath("$.processingStatus").value("COMPLETED"));
        assertCompleted(item);
        review(item, true, "").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REFUND_BLOCKED"));
        assertThat(auditCount(item)).isEqualTo(1);
        verify(gateway, times(1)).cancelRefund(item.paymentKey(), item.amount(), item.refundId());
        openSnapshot(item.purchaseId()).andExpect(status().isForbidden());
        listRefunds("DONE").andExpect(jsonPath("$[0].processingStatus").value("COMPLETED"));
    }

    @Test
    void rejectsOnlyPendingRefundsAndAllowsOpeningAgain() throws Exception {
        var item = newRefund();
        review(item, false, "   ").andExpect(status().isBadRequest());
        review(item, false, "신청 내용 확인").andExpect(status().isOk())
                .andExpect(jsonPath("$.processingStatus").value("REJECTED"))
                .andExpect(jsonPath("$.refund.rejectReason").value("신청 내용 확인"));
        assertThat(auditCount(item)).isEqualTo(1);
        review(item, true, "").andExpect(status().isConflict());
        openSnapshot(item.purchaseId()).andExpect(status().isOk());
        verify(gateway, never()).cancelRefund(anyString(), anyInt(), org.mockito.ArgumentMatchers.anyLong());
    }

    @ParameterizedTest
    @ValueSource(strings = {"VIEWED", "SETTLED", "EXPIRED"})
    void adminApprovalRevalidatesEligibility(String condition) throws Exception {
        var item = newRefund();
        switch (condition) {
            case "VIEWED" -> jdbc.update("UPDATE collection_purchases SET first_viewed_at = now() WHERE id = ?", item.purchaseId());
            case "SETTLED" -> jdbc.update("UPDATE collection_purchases SET settlement_id = ? WHERE id = ?",
                    fixtureSettlement(false), item.purchaseId());
            case "EXPIRED" -> jdbc.update("""
                    UPDATE refunds SET created_at = (SELECT created_at + interval '168 hours'
                        FROM collection_purchases WHERE id = ?) WHERE id = ?
                    """, item.purchaseId(), item.refundId());
            default -> throw new AssertionError(condition);
        }
        review(item, true, "").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REFUND_BLOCKED"));
        assertThat(refundStatus(item)).isEqualTo("REQUESTED");
        assertThat(auditCount(item)).isZero();
        verify(gateway, never()).cancelRefund(anyString(), anyInt(), org.mockito.ArgumentMatchers.anyLong());
    }

    @ParameterizedTest
    @ValueSource(strings = {"PARTIAL", "MISMATCHED_KEY", "MISMATCHED_AMOUNT", "TIMEOUT"})
    void uncertainPgResultsKeepAccessBlocked(String result) throws Exception {
        var item = newRefund();
        mockRefundInquiry(item, "DONE", item.amount());
        GatewayInquiry canceled = switch (result) {
            case "PARTIAL" -> inquiry(item, "PARTIAL_CANCELED", 100);
            case "MISMATCHED_KEY" -> GatewayInquiry.found("CANCELED", "wrong", item.orderId(), item.amount(), 0, null, "CARD");
            case "MISMATCHED_AMOUNT" -> GatewayInquiry.found("CANCELED", item.paymentKey(), item.orderId(), item.amount() + 1, 0, null, "CARD");
            case "TIMEOUT" -> GatewayInquiry.unknown("PG_TIMEOUT");
            default -> throw new AssertionError(result);
        };
        when(gateway.cancelRefund(item.paymentKey(), item.amount(), item.refundId())).thenReturn(canceled);
        review(item, true, "").andExpect(status().isAccepted())
                .andExpect(jsonPath("$.processingStatus").value("CANCEL_UNKNOWN"));
        openSnapshot(item.purchaseId()).andExpect(status().isConflict());
        review(item, false, "반려 불가").andExpect(status().isConflict());
        review(item, true, "").andExpect(status().isAccepted());
        verify(gateway, times(1)).cancelRefund(item.paymentKey(), item.amount(), item.refundId());
    }

    @Test
    void refundRecoveryInquiresBeforeRetryingTheSameCancellation() throws Exception {
        var item = newRefund();
        mockRefundInquiry(item, "DONE", item.amount());
        when(gateway.cancelRefund(item.paymentKey(), item.amount(), item.refundId()))
                .thenReturn(GatewayInquiry.unknown("PG_TIMEOUT"), inquiry(item, "CANCELED", 0));
        review(item, true, "").andExpect(status().isAccepted());
        ageClaim(item);
        assertThat(refundRecovery.recoverRefunds()).isEqualTo(1);
        assertCompleted(item);
        var order = org.mockito.Mockito.inOrder(gateway);
        order.verify(gateway).inquireByPaymentKey(item.paymentKey());
        order.verify(gateway).cancelRefund(item.paymentKey(), item.amount(), item.refundId());
        order.verify(gateway).inquireByPaymentKey(item.paymentKey());
        order.verify(gateway).cancelRefund(item.paymentKey(), item.amount(), item.refundId());
    }

    @Test
    void overlappingRecoveryRunsCannotClaimTheSameRefund() throws Exception {
        var item = newRefund();
        review(item, true, "").andExpect(status().isAccepted());
        ageClaim(item);
        CountDownLatch inquiryEntered = new CountDownLatch(1);
        CountDownLatch reply = new CountDownLatch(1);
        when(gateway.inquireByPaymentKey(item.paymentKey())).thenAnswer(invocation -> {
            inquiryEntered.countDown();
            assertThat(reply.await(10, TimeUnit.SECONDS)).isTrue();
            return inquiry(item, "CANCELED", 0);
        });
        try (ExecutorService threads = Executors.newSingleThreadExecutor()) {
            var first = threads.submit(refundRecovery::recoverRefunds);
            try {
                assertThat(inquiryEntered.await(10, TimeUnit.SECONDS)).isTrue();
                assertThat(refundRecovery.recoverRefunds()).isZero();
            } finally {
                reply.countDown();
            }
            assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(1);
        }
        assertCompleted(item);
        verify(gateway, never()).cancelRefund(item.paymentKey(), item.amount(), item.refundId());
    }

    @Test
    void recoveryStopsSendingCancellationsAfterTheIdempotencyWindow() throws Exception {
        var item = newRefund();
        review(item, true, "").andExpect(status().isAccepted());
        jdbc.update("UPDATE refunds SET processed_at = now() - interval '16 days' WHERE id = ?", item.refundId());
        ageClaim(item);
        mockRefundInquiry(item, "DONE", item.amount());
        assertThat(refundRecovery.recoverRefunds()).isZero();
        assertThat(refundStatus(item)).isEqualTo("CANCEL_UNKNOWN");
        verify(gateway, never()).cancelRefund(item.paymentKey(), item.amount(), item.refundId());
    }

    @Test
    void recoveryKeepsGoingAfterAnotherRefundLookupFails() throws Exception {
        var failed = newRefund();
        String orderId = approve(onSaleCollection(seller));
        var succeeding = refundFor(purchaseIdFor(orderId));
        review(failed, true, "").andExpect(status().isAccepted());
        review(succeeding, true, "").andExpect(status().isAccepted());
        ageClaim(failed);
        ageClaim(succeeding);
        when(gateway.inquireByPaymentKey(failed.paymentKey())).thenThrow(new IllegalStateException("PG transport fixture"));
        mockRefundInquiry(succeeding, "CANCELED", 0);
        assertThat(refundRecovery.recoverRefunds()).isEqualTo(1);
        assertThat(refundStatus(failed)).isEqualTo("CANCEL_UNKNOWN");
        assertCompleted(succeeding);
    }

    @Test
    void webhookWinsWithoutLettingTheOldAdministratorOrRecoveryOverwriteCompletion() throws Exception {
        var item = newRefund();
        mockRefundInquiry(item, "DONE", item.amount());
        CountDownLatch cancelEntered = new CountDownLatch(1);
        CountDownLatch reply = new CountDownLatch(1);
        when(gateway.cancelRefund(item.paymentKey(), item.amount(), item.refundId())).thenAnswer(invocation -> {
            cancelEntered.countDown();
            assertThat(reply.await(10, TimeUnit.SECONDS)).isTrue();
            return GatewayInquiry.unknown("LATE_TIMEOUT");
        });
        try (ExecutorService threads = Executors.newSingleThreadExecutor()) {
            var approval = threads.submit(() -> review(item, true, ""));
            try {
                assertThat(cancelEntered.await(10, TimeUnit.SECONDS)).isTrue();
                review(item, true, "").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REFUND_BLOCKED"));
                review(item, false, "처리 중").andExpect(status().isConflict());
                ageClaim(item);
                mockRefundInquiry(item, "CANCELED", 0);
                postWebhook(webhookEvent(item.orderId(), item.paymentKey())).andExpect(status().isOk());
                assertThat(refundRecovery.recoverRefunds()).isZero();
            } finally {
                reply.countDown();
            }
            approval.get(10, TimeUnit.SECONDS).andExpect(status().isOk());
        }
        assertCompleted(item);
        verify(gateway, times(1)).cancelRefund(item.paymentKey(), item.amount(), item.refundId());
    }

    @Test
    void pgSuccessWithDbFailureLeavesPurchaseActiveAndCanRecoverFromLookup() throws Exception {
        var item = newRefund();
        mockRefundInquiry(item, "DONE", item.amount());
        when(gateway.cancelRefund(item.paymentKey(), item.amount(), item.refundId())).thenReturn(inquiry(item, "CANCELED", 0));
        var firstFailure = new java.util.concurrent.atomic.AtomicBoolean(true);
        doAnswer(invocation -> {
            Refund refund = invocation.getArgument(0);
            if (refund.getStatus() == RefundStatus.COMPLETED && firstFailure.getAndSet(false)) {
                throw new IllegalStateException("DB failure fixture");
            }
            return invocation.callRealMethod();
        }).when(refundRows).update(org.mockito.ArgumentMatchers.any(Refund.class));

        review(item, true, "").andExpect(status().isAccepted());
        assertThat(refundStatus(item)).isEqualTo("CANCEL_UNKNOWN");
        assertThat(jdbc.queryForObject("SELECT status FROM collection_purchases WHERE id = ?", String.class, item.purchaseId()))
                .isEqualTo("ACTIVE");
        ageClaim(item);
        mockRefundInquiry(item, "CANCELED", 0);
        assertThat(refundRecovery.recoverRefunds()).isEqualTo(1);
        assertCompleted(item);
        verify(gateway, times(1)).cancelRefund(item.paymentKey(), item.amount(), item.refundId());
    }

    @Test
    void auditFailureRollsBackApprovalAndPreventsAnyPgCall() throws Exception {
        var item = newRefund();
        doAnswer(invocation -> {
            invocation.callRealMethod();
            throw new IllegalStateException("audit failure fixture");
        }).when(AopTestUtils.<AdminActionLogUseCase>getUltimateTargetObject(adminLogs))
                .record(org.mockito.ArgumentMatchers.any());
        review(item, true, "").andExpect(status().isInternalServerError());
        assertThat(refundStatus(item)).isEqualTo("REQUESTED");
        assertThat(auditCount(item)).isZero();
        verify(gateway, never()).inquireByPaymentKey(item.paymentKey());
    }

    private RefundFixture newRefund() throws Exception {
        return refundFor(createRefundablePurchase());
    }

    private RefundFixture refundFor(long purchaseId) {
        var request = purchaseRefunds.request(buyer, purchaseId, "DUPLICATE", "");
        var payment = paymentRows.findById(request.purchase().getPaymentId()).orElseThrow();
        long refundId = jdbc.queryForObject("SELECT id FROM refunds WHERE payment_id = ?", Long.class, payment.getId());
        return new RefundFixture(purchaseId, refundId, payment.getOrderId(), payment.getPaymentKey(), payment.getAmount());
    }

    private record RefundFixture(long purchaseId, long refundId, String orderId, String paymentKey, int amount) {
    }

    private MockHttpSession adminSession() {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(AdminSessionAuthenticationFilter.ADMIN_SESSION, new AdminPrincipal(admins.getFirst()));
        return session;
    }

    private ResultActions listRefunds(String group) throws Exception {
        return mvc.perform(get("/api/v1/admin/refunds").servletPath("/api/v1").param("status", group).session(adminSession()));
    }

    private ResultActions review(RefundFixture item, boolean approve, String reason) throws Exception {
        return mvc.perform(post("/api/v1/admin/refunds/" + item.purchaseId()).servletPath("/api/v1").with(csrf())
                .session(adminSession()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"approve\":" + approve + ",\"rejectReason\":\"" + reason + "\"}"));
    }

    private GatewayInquiry inquiry(RefundFixture item, String state, int balance) {
        return GatewayInquiry.found(state, item.paymentKey(), item.orderId(), item.amount(), balance, null, "CARD");
    }

    private void mockRefundInquiry(RefundFixture item, String state, int balance) {
        when(gateway.inquireByPaymentKey(item.paymentKey())).thenReturn(inquiry(item, state, balance));
    }

    private String refundStatus(RefundFixture item) {
        return jdbc.queryForObject("SELECT status FROM refunds WHERE id = ?", String.class, item.refundId());
    }

    private void ageClaim(RefundFixture item) {
        jdbc.update("UPDATE refunds SET updated_at = now() - interval '5 minutes' WHERE id = ?", item.refundId());
    }

    private int auditCount(RefundFixture item) {
        return jdbc.queryForObject("SELECT count(*) FROM admin_action_logs WHERE target_type = 'PURCHASE' AND target_id = ?",
                Integer.class, item.purchaseId());
    }

    private void assertCompleted(RefundFixture item) {
        assertThat(refundStatus(item)).isEqualTo("COMPLETED");
        assertThat(jdbc.queryForObject("SELECT status FROM collection_purchases WHERE id = ?", String.class, item.purchaseId()))
                .isEqualTo("REFUNDED");
        assertThat(paymentRows.findByOrderId(item.orderId()).orElseThrow().getStatus().name()).isEqualTo("APPROVED");
    }

    @Test
    void closesOnlyEligibleSalesAndCarriesLateRejectedRefundsToTheNextMonth() throws Exception {
        approveCreator(seller, true);
        var first = settlementSale(null);
        var second = settlementSale(null);
        var rejected = settlementSale("REJECTED");
        var pending = settlementSale("REQUESTED");
        var processing = settlementSale("PROCESSING");
        var unknown = settlementSale("CANCEL_UNKNOWN");
        var completed = settlementSale("COMPLETED");
        var refunded = settlementSale(null);
        jdbc.update("UPDATE collection_purchases SET status = 'REFUNDED' WHERE id = ?", refunded.purchaseId());
        jdbc.update("UPDATE collection_purchases SET fee_amount = 3500 WHERE id = ?", second.purchaseId());

        var result = closeMonth(period()).andExpect(status().isOk())
                .andExpect(jsonPath("$.sales").value(135000)).andExpect(jsonPath("$.fees").value(8500))
                .andExpect(jsonPath("$.netAmount").value(126500)).andReturn().getResponse();
        long settlementId = Long.parseLong(JsonPath.read(result.getContentAsString(), "$.id"));
        assertThat(linkedTo(first)).isEqualTo(settlementId);
        assertThat(linkedTo(second)).isEqualTo(settlementId);
        assertThat(linkedTo(rejected)).isEqualTo(settlementId);
        for (var excluded : List.of(pending, processing, unknown, completed, refunded)) {
            assertThat(linkedTo(excluded)).isNull();
        }
        jdbc.update("""
                UPDATE refunds SET status='REJECTED', handled_by=?, processed_at=now(), reject_reason='반려'
                WHERE payment_id IN (SELECT payment_id FROM collection_purchases WHERE id IN (?, ?, ?))
                """, admins.getFirst(), pending.purchaseId(), processing.purchaseId(), unknown.purchaseId());
        closeMonth(period()).andExpect(jsonPath("$.id").value(Long.toString(settlementId)));
        assertThat(linkedTo(pending)).isNull();
        var next = settlementClose.close(admins.getFirst(), sellerUsername(), period().plusMonths(1)).orElseThrow();
        assertThat(next.getTotalSales()).isEqualTo(135000L);
        assertThat(linkedTo(pending)).isEqualTo(next.getId());
        assertThat(linkedTo(first)).isEqualTo(settlementId);
    }

    @Test
    void simultaneousClosesCannotDuplicateTheMonthOrPurchaseLinks() throws Exception {
        approveCreator(seller, true);
        var first = settlementSale(null);
        settlementSale(null);
        settlementSale(null);
        try (ExecutorService threads = Executors.newSingleThreadExecutor()) {
            var contender = new TransactionTemplate(transactionManager).execute(transaction -> {
                var settlement = settlementClose.close(admins.getFirst(), sellerUsername(), period()).orElseThrow();
                int closingPid = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
                assertThat(linkedTo(first)).isEqualTo(settlement.getId());
                var attempt = threads.submit(() -> closeMonth(period()));
                awaitPurchaseLockWait(closingPid);
                return Map.entry(settlement.getId(), attempt);
            });
            contender.getValue().get(10, TimeUnit.SECONDS).andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(Long.toString(contender.getKey())));
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM creator_settlements WHERE creator_id = ?", Integer.class, seller))
                .isEqualTo(1);
    }

    @Test
    void automaticCloseUsesStoredFeesAndSharesAnIdempotentCloseWithManual() throws Exception {
        approveCreator(seller, true);
        var first = settlementSale(null);
        var second = settlementSale(null);
        var third = settlementSale(null);
        var excluded = settlementSale("CANCEL_UNKNOWN");
        jdbc.update("UPDATE collection_purchases SET fee_rate=0.10, fee_amount=4500 WHERE id=?", second.purchaseId());
        jdbc.update("UPDATE collection_purchases SET fee_rate=0.20, fee_amount=9000 WHERE id=?", third.purchaseId());
        jdbc.update("UPDATE creator_grades SET fee_rate = 0.90 WHERE id=(SELECT grade_id FROM creators WHERE user_id=?)", seller);
        var month = YearMonth.now(ZoneOffset.UTC).minusMonths(1);
        try (ExecutorService threads = Executors.newSingleThreadExecutor()) {
            var contender = new TransactionTemplate(transactionManager).execute(transaction -> {
                settlementClose.closeAutomatically(seller, month);
                int closingPid = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
                var attempt = threads.submit(() -> closeMonth(month));
                awaitPurchaseLockWait(closingPid);
                return attempt;
            });
            contender.get(10, TimeUnit.SECONDS).andExpect(status().isOk())
                    .andExpect(jsonPath("$.sales").value(135000)).andExpect(jsonPath("$.fees").value(16000))
                    .andExpect(jsonPath("$.netAmount").value(119000));
        }
        try {
            settlementAutoClose.closePreviousMonth();
            settlementAutoClose.closePreviousMonth();
            assertThat(linkedTo(first)).isNotNull();
            assertThat(linkedTo(second)).isEqualTo(linkedTo(first));
            assertThat(linkedTo(third)).isEqualTo(linkedTo(first));
            assertThat(linkedTo(excluded)).isNull();
            assertThat(jdbc.queryForList("SELECT admin_id FROM settlement_events WHERE settlement_id = ?", Long.class, linkedTo(first)))
                    .containsExactly((Long) null);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM settlement_auto_runs WHERE period = ?", Integer.class, month.atDay(1)))
                    .isEqualTo(1);
        } finally {
            jdbc.update("DELETE FROM settlement_auto_runs WHERE period = ?", month.atDay(1));
        }
    }

    @Test
    void failedCloseRollsBackBothTheSettlementAndAllLinks() throws Exception {
        approveCreator(seller, true);
        var first = settlementSale(null);
        settlementSale(null);
        settlementSale(null);
        new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
            var settled = settlementClose.close(admins.getFirst(), sellerUsername(), period()).orElseThrow();
            assertThat(linkedTo(first)).isEqualTo(settled.getId());
            transaction.setRollbackOnly();
        });
        assertThat(linkedTo(first)).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM creator_settlements WHERE creator_id = ?", Integer.class, seller))
                .isZero();
    }

    @Test
    void pendingRefundThatWinsThePurchaseLockIsExcludedFromClosing() throws Exception {
        approveCreator(seller, true);
        var first = settlementSale(null);
        settlementSale(null);
        settlementSale(null);
        var disputed = settlementSale(null);
        try (ExecutorService threads = Executors.newSingleThreadExecutor()) {
            var close = new TransactionTemplate(transactionManager).execute(transaction -> {
                // 요청이 유효했던 시점에 생성된 신청을 구매 행과 같은 트랜잭션으로 커밋합니다.
                jdbc.queryForObject("SELECT id FROM collection_purchases WHERE id = ? FOR UPDATE", Long.class, disputed.purchaseId());
                insertSettlementRefund(disputed, "REQUESTED");
                int requestingPid = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
                var attempt = threads.submit(() -> closeMonth(period()));
                awaitPurchaseLockWait(requestingPid);
                return attempt;
            });
            close.get(10, TimeUnit.SECONDS).andExpect(status().isOk()).andExpect(jsonPath("$.sales").value(135000));
            assertThat(linkedTo(disputed)).isNull();
            assertThat(linkedTo(first)).isNotNull();
        }
    }

    @Test
    void adminsCanReadSettlementOperationsWithoutExposingAccountSecrets() throws Exception {
        approveCreator(seller, true);
        var first = settlementSale(null);
        settlementSale(null);
        settlementSale(null);
        var pending = settlementSale("REQUESTED");
        long id = settlementClose.close(admins.getFirst(), sellerUsername(), period()).orElseThrow().getId();
        payoutAccounts.save(seller, new PayoutAccountUseCase.SaveCommand("\uad6d\ubbfc\uc740\ud589", "123456789012", "\ud14c\uc2a4\ud2b8"));

        final String base = "/api/v1/admin/settlements";
        mvc.perform(get(base).servletPath("/api/v1")).andExpect(status().isUnauthorized());
        mvc.perform(get(base).servletPath("/api/v1").with(authentication(member(seller)))).andExpect(status().isForbidden());
        mvc.perform(get(base).servletPath("/api/v1").session(adminSession()).param("status", "PAID"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(get(base).servletPath("/api/v1").session(adminSession()).param("q", sellerUsername()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].preTaxAmount").value(127500))
                .andExpect(jsonPath("$.items[0].status").value("PENDING"));
        mvc.perform(get(base + "/" + id).servletPath("/api/v1").session(adminSession()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(Long.toString(id)))
                .andExpect(jsonPath("$.sales.items.length()").value(3))
                .andExpect(jsonPath("$.account.accountNumberMasked").value("********9012"))
                .andExpect(jsonPath("$.account.updatedAt").exists())
                .andExpect(jsonPath("$.account.accountNumber").doesNotExist())
                .andExpect(jsonPath("$.warnings.accountChangedAt").exists())
                .andExpect(jsonPath("$.warnings.pendingRefunds").value(1))
                .andExpect(jsonPath("$.events.items[0].action").value("CLOSE"));
        mvc.perform(get(base + "/999999999").servletPath("/api/v1").session(adminSession()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("SETTLEMENT_NOT_FOUND"));
        mvc.perform(get(base + "/accruals").servletPath("/api/v1").session(adminSession()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].pendingShare").value(42500))
                .andExpect(jsonPath("$.items[0].eligible").value(false));
        String sellerPublicId = jdbc.queryForObject("SELECT public_id::text FROM users WHERE id = ?", String.class, seller);
        mvc.perform(get(base + "/creators/" + sellerPublicId + "/sales").servletPath("/api/v1").session(adminSession()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].gross").value(180000))
                .andExpect(jsonPath("$.total.fee").value(10000));
        assertThat(linkedTo(first)).isEqualTo(id);
        assertThat(linkedTo(pending)).isNull();
        mvc.perform(get("/api/v1/admin/stats").servletPath("/api/v1").session(adminSession()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.scheduledSettlements").value(1));
        jdbc.update("UPDATE creator_settlements SET status = 'HELD' WHERE id = ?", id);
        mvc.perform(get("/api/v1/admin/stats").servletPath("/api/v1").session(adminSession()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.scheduledSettlements").value(0));
    }

    @Test
    void creatorEarningsAreScopedAndPaginatedWithStableTies() throws Exception {
        approveCreator(seller, true);
        approveCreator(buyer, true);
        var first = settlementSale(null);
        for (int i = 0; i < 25; i++) settlementSale(null);
        String path = "/api/v1/me/creator/earnings";
        mvc.perform(get(path).servletPath("/api/v1")).andExpect(status().isUnauthorized());
        mvc.perform(get(path).servletPath("/api/v1").with(authentication(member(seller))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sales.items.length()").value(25))
                .andExpect(jsonPath("$.sales.hasNext").value(true))
                .andExpect(jsonPath("$.summary.totalSales").value(1170000))
                .andExpect(jsonPath("$.payout.share").value(1105000));
        String firstCollection = jdbc.queryForObject("""
                SELECT c.public_id::text FROM collection_purchases p
                JOIN collections c ON c.id = p.collection_id WHERE p.id = ?
                """, String.class, first.purchaseId());
        mvc.perform(get(path).servletPath("/api/v1").with(authentication(member(seller))).param("page", "1").param("userId", Long.toString(buyer)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sales.items[0].collectionId").value(firstCollection))
                .andExpect(jsonPath("$.sales.items[0].id").doesNotExist())
                .andExpect(jsonPath("$.sales.items[0].settlementId").doesNotExist())
                .andExpect(jsonPath("$.sales.items[0].buyerUsername").doesNotExist())
                .andExpect(jsonPath("$.sales.hasNext").value(false));
        mvc.perform(get(path).servletPath("/api/v1").with(authentication(member(buyer))).param("userId", Long.toString(seller)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sales.items").isEmpty())
                .andExpect(jsonPath("$.summary.totalSales").value(0));
        jdbc.update("UPDATE creators SET status = 'SUSPENDED' WHERE user_id = ?", seller);
        mvc.perform(get(path).servletPath("/api/v1").with(authentication(member(seller)))).andExpect(status().isForbidden());
    }

    @Test
    void holdAndReleaseAreAtomicAndPayoutRemainsUnavailable() throws Exception {
        approveCreator(seller, true);
        var sale = settlementSale(null);
        settlementSale(null);
        settlementSale(null);
        long admin = admins.getFirst();
        long id = settlementClose.close(admin, sellerUsername(), period()).orElseThrow().getId();
        jdbc.update("UPDATE creator_settlements SET status='CONFIRMED', confirmed_at=now() WHERE id=?", id);
        String path = "/api/v1/admin/settlements/" + id;
        String hold = "{\"action\":\"HOLD\",\"reason\":\"\uac80\uc99d \uc911\"}";
        mvc.perform(post(path).servletPath("/api/v1").session(adminSession()).contentType(MediaType.APPLICATION_JSON)
                .content(hold)).andExpect(status().isForbidden());
        mvc.perform(post(path).servletPath("/api/v1").session(adminSession()).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"action\":\"HOLD\",\"reason\":\"  \"}"))
                .andExpect(status().isBadRequest());

        try (ExecutorService worker = Executors.newSingleThreadExecutor()) {
            var contender = new TransactionTemplate(transactionManager).execute(transaction -> {
                transitions.change(admin, id, SettlementTransitionUseCase.Action.HOLD, "\uac80\uc99d \uc911");
                int closingPid = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
                var attempt = worker.submit(() -> mvc.perform(post(path).servletPath("/api/v1").session(adminSession()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(hold)));
                awaitPurchaseLockWait(closingPid);
                return attempt;
            });
            contender.get(10, TimeUnit.SECONDS).andExpect(status().isConflict());
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM settlement_events WHERE settlement_id = ? AND action='HOLD'",
                Integer.class, id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT admin_id FROM settlement_events WHERE settlement_id = ? AND action='HOLD'",
                Long.class, id)).isEqualTo(admin);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM admin_action_logs WHERE target_type='SETTLEMENT' AND target_id=? AND action_type='HOLD_SETTLEMENT'",
                Integer.class, id)).isEqualTo(1);

        new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
            transitions.change(admin, id, SettlementTransitionUseCase.Action.RELEASE, null);
            transaction.setRollbackOnly();
        });
        assertThat(jdbc.queryForObject("SELECT status FROM creator_settlements WHERE id=?", String.class, id)).isEqualTo("HELD");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM settlement_events WHERE settlement_id=? AND action='RELEASE'",
                Integer.class, id)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM admin_action_logs WHERE target_type='SETTLEMENT' AND target_id=? AND action_type='RELEASE_SETTLEMENT'",
                Integer.class, id)).isZero();
        mvc.perform(post(path).servletPath("/api/v1").session(adminSession()).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"action\":\"RELEASE\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONFIRMED"));
        assertThat(jdbc.queryForObject("SELECT from_status || '->' || to_status FROM settlement_events WHERE settlement_id=? AND action='RELEASE'",
                String.class, id)).isEqualTo("HELD->CONFIRMED");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM settlement_events WHERE settlement_id=?", id))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(linkedTo(sale)).isEqualTo(id);
        assertThat(jdbc.queryForObject("SELECT net_amount FROM creator_settlements WHERE id=?", Long.class, id)).isEqualTo(127500L);
        for (String action : List.of("transfers", "paid")) {
            mvc.perform(post("/api/v1/admin/settlements/" + action).servletPath("/api/v1").session(adminSession()).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[\"" + id + "\"]}"))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SETTLEMENT_PAYOUT_UNAVAILABLE"));
        }
    }

    @Test
    void externalCancellationWaitsForCloseThenHoldsTheSettlement() throws Exception {
        approveCreator(seller, true);
        var canceled = settlementSale(null);
        settlementSale(null);
        settlementSale(null);
        try (ExecutorService threads = Executors.newSingleThreadExecutor()) {
            var webhook = new TransactionTemplate(transactionManager).execute(transaction -> {
                settlementClose.close(admins.getFirst(), sellerUsername(), period()).orElseThrow();
                int closingPid = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
                var attempt = threads.submit(() -> fullCancel(canceled));
                awaitPurchaseLockWait(closingPid);
                return attempt;
            });
            webhook.get(10, TimeUnit.SECONDS);
        }
        fullCancel(canceled);
        assertThat(jdbc.queryForObject("SELECT status FROM creator_settlements WHERE id = ?", String.class, linkedTo(canceled)))
                .isEqualTo("HELD");
        assertThat(jdbc.queryForObject("SELECT total_sales FROM creator_settlements WHERE id = ?", Long.class, linkedTo(canceled)))
                .isEqualTo(135000L);
        assertAdjustment(canceled, "PAYOUT_HELD");
        assertThatThrownBy(() -> transitions.change(admins.getFirst(), linkedTo(canceled), SettlementTransitionUseCase.Action.RELEASE, null))
                .isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.getErrorCode())
                        .isEqualTo(SettlementErrorCode.SETTLEMENT_STATE_CONFLICT));
    }

    @Test
    void fullCancellationAfterPayoutKeepsThePaidLedgerAndRecordsOneAdjustment() throws Exception {
        approveCreator(seller, true);
        var canceled = settlementSale(null);
        long settlement = fixtureSettlement(true);
        jdbc.update("UPDATE collection_purchases SET settlement_id = ? WHERE id = ?", settlement, canceled.purchaseId());
        OffsetDateTime paidAt = jdbc.queryForObject("SELECT paid_at FROM creator_settlements WHERE id = ?", OffsetDateTime.class, settlement);
        fullCancel(canceled);
        fullCancel(canceled);
        assertAdjustment(canceled, "PAID_REVIEW_REQUIRED");
        assertThat(linkedTo(canceled)).isEqualTo(settlement);
        assertThat(jdbc.queryForObject("SELECT status FROM creator_settlements WHERE id = ?", String.class, settlement)).isEqualTo("PAID");
        assertThat(jdbc.queryForObject("SELECT paid_at FROM creator_settlements WHERE id = ?", OffsetDateTime.class, settlement)).isEqualTo(paidAt);
        assertThatThrownBy(() -> transitions.change(admins.getFirst(), settlement, SettlementTransitionUseCase.Action.HOLD, "review"))
                .isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.getErrorCode())
                        .isEqualTo(SettlementErrorCode.SETTLEMENT_STATE_CONFLICT));
    }

    @Test
    void refundRequestWaitingOnCloseCannotChangeALinkedPurchase() throws Exception {
        approveCreator(seller, true);
        var sale = settlementSale(null);
        settlementSale(null);
        settlementSale(null);
        try (ExecutorService threads = Executors.newSingleThreadExecutor()) {
            var requested = new TransactionTemplate(transactionManager).execute(transaction -> {
                settlementClose.close(admins.getFirst(), sellerUsername(), period()).orElseThrow();
                int closingPid = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
                var attempt = threads.submit(() -> requestRefund(sale.purchaseId()));
                awaitPurchaseLockWait(closingPid);
                return attempt;
            });
            requested.get(10, TimeUnit.SECONDS).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("REFUND_BLOCKED"));
        }
        assertThat(linkedTo(sale)).isNotNull();
        assertThat(refundCount(sale.purchaseId())).isZero();
    }

    @Test
    void cancellationThatWinsThePurchaseLockIsExcludedAndCreatesNoAdjustment() throws Exception {
        approveCreator(seller, true);
        var canceled = settlementSale(null);
        settlementSale(null);
        settlementSale(null);
        settlementSale(null);
        try (ExecutorService threads = Executors.newSingleThreadExecutor()) {
            var close = new TransactionTemplate(transactionManager).execute(transaction -> {
                fullCancel(canceled);
                int cancelingPid = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
                var attempt = threads.submit(() -> closeMonth(period()));
                awaitPurchaseLockWait(cancelingPid);
                return attempt;
            });
            close.get(10, TimeUnit.SECONDS).andExpect(status().isOk()).andExpect(jsonPath("$.sales").value(135000));
        }
        assertThat(linkedTo(canceled)).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM settlement_cancellation_adjustments WHERE purchase_id = ?",
                Integer.class, canceled.purchaseId())).isZero();
    }

    @Test
    void failedAdjustmentRollsBackTheHoldAndPurchaseRevocation() throws Exception {
        approveCreator(seller, true);
        var canceled = settlementSale(null);
        long settlement = fixtureSettlement(false);
        jdbc.update("UPDATE collection_purchases SET settlement_id = ? WHERE id = ?", settlement, canceled.purchaseId());
        doAnswer(invocation -> {
            invocation.callRealMethod();
            throw new IllegalStateException("adjustment failure fixture");
        }).when(settlementRows).recordExternalCancellation(org.mockito.ArgumentMatchers.eq(settlement),
                org.mockito.ArgumentMatchers.eq(canceled.purchaseId()), org.mockito.ArgumentMatchers.any());

        assertThatThrownBy(() -> fullCancel(canceled)).isInstanceOf(IllegalStateException.class)
                .hasMessage("adjustment failure fixture");
        assertThat(jdbc.queryForObject("SELECT status FROM collection_purchases WHERE id = ?", String.class, canceled.purchaseId()))
                .isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("SELECT status FROM creator_settlements WHERE id = ?", String.class, settlement))
                .isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM settlement_cancellation_adjustments WHERE purchase_id = ?",
                Integer.class, canceled.purchaseId())).isZero();
    }

    private static YearMonth period() {
        return YearMonth.now(ZoneOffset.UTC).minusMonths(2);
    }

    private String sellerUsername() {
        return jdbc.queryForObject("SELECT username FROM users WHERE id = ?", String.class, seller);
    }

    private ResultActions closeMonth(YearMonth period) throws Exception {
        return mvc.perform(post("/api/v1/admin/settlements/close").servletPath("/api/v1").with(csrf())
                .session(adminSession()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"period\":\"" + period + "\",\"sellerUsername\":\"" + sellerUsername() + "\"}"));
    }

    private SettlementSale settlementSale(String refundState) throws Exception {
        String order = approve(onSaleCollection(seller));
        long purchaseId = purchaseIdFor(order);
        OffsetDateTime soldAt = period().atDay(3).atStartOfDay().atOffset(ZoneOffset.UTC);
        jdbc.update("UPDATE payments SET amount = 45000, approved_at = ? WHERE order_id = ?", soldAt, order);
        jdbc.update("UPDATE collection_purchases SET amount = 45000, fee_amount = 2500, created_at = ? WHERE id = ?", soldAt, purchaseId);
        var sale = new SettlementSale(purchaseId, order, "pay-" + order);
        if (refundState != null) insertSettlementRefund(sale, refundState);
        return sale;
    }

    private void insertSettlementRefund(SettlementSale sale, String state) {
        boolean requested = state.equals("REQUESTED");
        jdbc.update("""
                INSERT INTO refunds (payment_id, requested_by, reason, detail, status, created_at, updated_at,
                        handled_by, processed_at, reject_reason, completed_at)
                SELECT payment_id, user_id, 'DUPLICATE', '', ?, created_at + interval '1 day', now(), ?, ?, ?, ?
                FROM collection_purchases WHERE id = ?
                """, state, requested ? null : admins.getFirst(), requested ? null : OffsetDateTime.now(),
                state.equals("REJECTED") ? "반려" : null, state.equals("COMPLETED") ? OffsetDateTime.now() : null, sale.purchaseId());
    }

    private long fixtureSettlement(boolean paid) {
        return jdbc.queryForObject("""
                INSERT INTO creator_settlements (creator_id, period_year, period_month, total_sales, total_fee,
                    net_amount, status, created_at, updated_at, paid_at)
                VALUES (?, ?, ?, 45000, 2500, 42500, ?, now(), now(), ?) RETURNING id
                """, Long.class, seller, period().getYear(), period().getMonthValue(), paid ? "PAID" : "PENDING",
                paid ? OffsetDateTime.now() : null);
    }

    private Long linkedTo(SettlementSale sale) {
        return jdbc.queryForObject("SELECT settlement_id FROM collection_purchases WHERE id = ?", Long.class, sale.purchaseId());
    }

    private void fullCancel(SettlementSale sale) {
        approvalSteps.applyInquiry(sale.order(), GatewayInquiry.found("CANCELED", sale.paymentKey(), sale.order(),
                45000, 0, null, "CARD"));
    }

    private void assertAdjustment(SettlementSale sale, String disposition) {
        assertThat(jdbc.queryForList("SELECT disposition FROM settlement_cancellation_adjustments WHERE purchase_id = ?",
                String.class, sale.purchaseId())).containsExactly(disposition);
        assertThat(jdbc.queryForObject("SELECT status FROM collection_purchases WHERE id = ?", String.class, sale.purchaseId()))
                .isEqualTo("REFUNDED");
    }

    private record SettlementSale(long purchaseId, String order, String paymentKey) {
    }

    private long createRefundablePurchase() throws Exception {
        approveCreator(seller, true);
        long purchaseId = purchaseIdFor(approve(onSaleCollection(seller)));
        jdbc.update("UPDATE collection_purchases SET created_at = now() - interval '1 day' WHERE id = ?", purchaseId);
        return purchaseId;
    }

    private int refundCount(long purchaseId) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM refunds r JOIN collection_purchases p ON p.payment_id = r.payment_id
                WHERE p.id = ?
                """, Integer.class, purchaseId);
    }

    private ResultActions requestRefund(long purchaseId) throws Exception {
        return mvc.perform(post("/api/v1/purchases/" + purchaseId + "/refunds").servletPath("/api/v1")
                .with(csrf()).with(authentication(member(buyer)))
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"DUPLICATE\"}"));
    }

    private ResultActions openSnapshot(long purchaseId) throws Exception {
        return mvc.perform(post("/api/v1/me/purchases/" + purchaseId + "/snapshot/open").servletPath("/api/v1")
                .with(csrf()).with(authentication(member(buyer))));
    }

    private void awaitPurchaseLockWait(int blockingPid) {
        await().atMost(10, TimeUnit.SECONDS).until(() -> Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM pg_stat_activity WHERE ? = ANY(pg_blocking_pids(pid))
                )
                """, Boolean.class, blockingPid)));
    }

    private static byte[] webhookEvent(String order, String key) {
        return ("{\"eventType\":\"PAYMENT_STATUS_CHANGED\",\"data\":{\"orderId\":\"" + order
                + "\",\"paymentKey\":\"" + key + "\"}}").getBytes(StandardCharsets.UTF_8);
    }

    private void postWhenReleased(CountDownLatch start, byte[] body) {
        try {
            start.await();
            postWebhook(body).andExpect(status().isOk());
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private ResultActions postWebhook(byte[] body) throws Exception {
        String time = OffsetDateTime.now().toString();
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("whsec_unit_fixture".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        mac.update(body);
        mac.update((byte) ':');
        mac.update(time.getBytes(StandardCharsets.UTF_8));
        String signature = "v1:" + Base64.getEncoder().encodeToString(mac.doFinal());
        return mvc.perform(post("/api/v1/payments/toss/webhook").servletPath("/api/v1")
                .contentType(MediaType.APPLICATION_JSON)
                .header("tosspayments-webhook-transmission-time", time)
                .header("tosspayments-webhook-signature", signature)
                .content(body));
    }

    private String approve(String collectionId) throws Exception {
        String orderId = prepare(collectionId);
        mvc.perform(post("/api/v1/payments/confirm").servletPath("/api/v1").with(csrf())
                        .with(authentication(member(buyer))).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\",\"paymentKey\":\"pay-" + orderId + "\",\"amount\":500}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.purchaseId").isNumber());
        return orderId;
    }

    private String onSaleCollection(long ownerId) throws Exception {
        String id = collectionId(create(ownerId, "{\"title\":\"paid\",\"visibility\":\"PUBLIC\",\"price\":500}"));
        for (int i = 0; i < 3; i++) {
            addPlace(ownerId, id);
        }
        mvc.perform(put("/api/v1/collections/" + id).servletPath("/api/v1").with(csrf())
                        .with(authentication(member(ownerId))).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"saleStatus\":\"ON_SALE\"}"))
                .andExpect(status().isOk());
        return id;
    }

    private void approveCreator(long userId, boolean withFee) {
        long application = jdbc.queryForObject("""
                INSERT INTO creator_applications (user_id, category, intro, plan)
                VALUES (?, 'CAFE', 'Intro', 'Plan') RETURNING id
                """, Long.class, userId);
        // 환불 처리와 정산 마감(#502부터 최고 관리자만)을 함께 쓰므로 최고 관리자
        long admin = jdbc.queryForObject("""
                INSERT INTO admins (username, password_hash, role, status)
                VALUES (?, 'fixture', 'SUPER_ADMIN', 'ACTIVE') RETURNING id
                """, Long.class, username());
        admins.add(admin);
        jdbc.update("""
                UPDATE creator_applications SET status = 'APPROVED', reviewer_admin_id = ?, reviewed_at = now()
                 WHERE id = ?
                """, admin, application);
        Long grade = null;
        if (withFee) {
            grade = jdbc.queryForObject("INSERT INTO creator_grades (name, fee_rate) VALUES (?, 0.10) RETURNING id",
                    Long.class, username());
            grades.add(grade);
        }
        jdbc.update("""
                INSERT INTO creators (user_id, approved_application_id, grade_id, status, approved_at)
                VALUES (?, ?, ?, 'APPROVED', now())
                """, userId, application, grade);
    }

    private ResultActions create(long userId, String body) throws Exception {
        return mvc.perform(post("/api/v1/collections").servletPath("/api/v1").with(csrf())
                .with(authentication(member(userId))).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static String collectionId(ResultActions result) throws Exception {
        return JsonPath.read(result.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
    }

    private void addPlace(long ownerId, String collection) {
        long place = jdbc.queryForObject("""
                INSERT INTO places (source_type, owner_id, name, location, category, visibility)
                VALUES ('SYSTEM', NULL, 'test', ST_SetSRID(ST_MakePoint(127, 37.5), 4326)::geography, 'CAFE', 'PUBLIC')
                RETURNING id
                """, Long.class);
        long saved = jdbc.queryForObject("""
                INSERT INTO saved_places (user_id, place_id, source_type) VALUES (?, ?, 'SEARCH') RETURNING id
                """, Long.class, ownerId, place);
        jdbc.update("""
                INSERT INTO collection_places (collection_id, saved_place_id, place_id, sort_order)
                SELECT id, ?, ?, place_count FROM collections WHERE public_id = ?::uuid
                """, saved, place, collection);
        jdbc.update("UPDATE collections SET place_count = place_count + 1 WHERE public_id = ?::uuid", collection);
    }

    private long user() {
        String name = username();
        long id = jdbc.queryForObject("INSERT INTO users (username, email) VALUES (?, ?) RETURNING id", Long.class, name,
                name + "@example.com");
        jdbc.update("""
                INSERT INTO user_terms_agreements (user_id, terms_id, agreed_at)
                SELECT ?, id, now() FROM terms WHERE is_required = TRUE
                """, id);
        return id;
    }

    private static String username() {
        return "p" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    private static UsernamePasswordAuthenticationToken member(long userId) {
        return UsernamePasswordAuthenticationToken.authenticated(
                new LoginUser(userId), null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
    }
}
