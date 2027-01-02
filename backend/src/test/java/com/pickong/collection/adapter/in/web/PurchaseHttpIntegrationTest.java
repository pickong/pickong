package com.pickong.collection.adapter.in.web;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pickong.TestcontainersConfiguration;
import com.pickong.common.security.LoginUser;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, PurchaseHttpIntegrationTest.RefundClockConfiguration.class})
@Transactional
class PurchaseHttpIntegrationTest {
    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-12-07T12:00:00Z");

    @TestConfiguration(proxyBeanMethods = false)
    static class RefundClockConfiguration {
        @Bean
        @Primary
        Clock refundTestClock() {
            return Clock.fixed(Instant.from(NOW), ZoneOffset.UTC);
        }
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    private long buyer;
    private long other;
    private long seller;
    private long purchaseId;
    private long paymentId;
    private UUID collectionPublicId;

    @BeforeEach
    void setUp() {
        buyer = user("buyer");
        other = user("other");
        seller = user("seller");
        long collectionId = jdbc.queryForObject("""
                INSERT INTO collections (owner_id, title, visibility, price, sale_enabled)
                VALUES (?, '구매한 컬렉션', 'PUBLIC', 1900, TRUE) RETURNING id
                """, Long.class, seller);
        collectionPublicId = jdbc.queryForObject("SELECT public_id FROM collections WHERE id = ?", UUID.class, collectionId);
        long versionId = jdbc.queryForObject("""
                INSERT INTO collection_versions (
                    collection_id, version_no, title, place_count, pin_color, fingerprint_version, content_fingerprint
                ) VALUES (?, 1, '구매 당시 제목', 0, 'GREEN', 1, decode(repeat('ab', 32), 'hex')) RETURNING id
                """, Long.class, collectionId);
        paymentId = jdbc.queryForObject("""
                INSERT INTO payments (
                    order_id, user_id, purpose, target_id, amount, status, created_at, updated_at
                ) VALUES (?, ?, 'COLLECTION', ?, 1900, 'APPROVED', now(), now()) RETURNING id
                """, Long.class, "order-" + buyer, buyer, collectionId);
        purchaseId = jdbc.queryForObject("""
                INSERT INTO collection_purchases (
                    collection_id, user_id, seller_id, payment_id, collection_version_id, amount, fee_rate, fee_amount,
                    status, created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, 1900, 0.33, 627, 'ACTIVE', now(), now()) RETURNING id
                """, Long.class, collectionId, buyer, seller, paymentId, versionId);
    }

    @Test
    void buyerKeepsTheSnapshotThroughSellerAndCollectionChangesExceptAnAdminHide() throws Exception {
        String snapshot = "/api/v1/me/purchases/" + purchaseId + "/snapshot";
        // 판매자 영구 정지, 무료 전환, 컬렉션 삭제 뒤에도 산 버전은 계속 열람
        jdbc.update("UPDATE users SET status = 'BANNED' WHERE id = ?", seller);
        jdbc.update("""
                UPDATE collections SET price = NULL, sale_enabled = FALSE, visibility = 'PRIVATE', deleted_at = now()
                 WHERE public_id = ?
                """, collectionPublicId);
        mvc.perform(get(snapshot).servletPath("/api/v1").with(authentication(member(buyer))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("구매 당시 제목"));

        // 관리자 숨김만 막고, 열람 기록도 남기지 않음
        jdbc.update("UPDATE collections SET hidden_at = now() WHERE public_id = ?", collectionPublicId);
        mvc.perform(get(snapshot).servletPath("/api/v1").with(authentication(member(buyer))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PURCHASE_SNAPSHOT_HIDDEN"));
        mvc.perform(post(snapshot + "/open").servletPath("/api/v1").with(csrf()).with(authentication(member(buyer))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PURCHASE_SNAPSHOT_HIDDEN"));
        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject(
                "SELECT first_viewed_at FROM collection_purchases WHERE id = ?", OffsetDateTime.class, purchaseId)).isNull();
        // 구매 상세(환불 신청 근거)는 그대로
        mvc.perform(get("/api/v1/me/purchases/" + purchaseId).servletPath("/api/v1").with(authentication(member(buyer))))
                .andExpect(status().isOk());
    }

    @Test
    void listsAndReadsOnlyTheBuyersPurchase() throws Exception {
        mvc.perform(get("/api/v1/me/purchases").servletPath("/api/v1").with(authentication(member(buyer))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(purchaseId))
                .andExpect(jsonPath("$[0].collectionId").value(collectionPublicId.toString()))
                .andExpect(jsonPath("$[0].amount").value(1900))
                .andExpect(jsonPath("$[0].feeAmount").value(627))
                .andExpect(jsonPath("$[0].title").value("구매 당시 제목"))
                .andExpect(jsonPath("$[0].sellerId").value(seller));
        mvc.perform(get("/api/v1/me/purchases/" + purchaseId).servletPath("/api/v1").with(authentication(member(buyer))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.firstViewedAt").doesNotExist())
                .andExpect(jsonPath("$.places").doesNotHaveJsonPath());
        mvc.perform(get("/api/v1/me/purchases/" + purchaseId).servletPath("/api/v1").with(authentication(member(other))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PURCHASE_NOT_FOUND"));
        mvc.perform(get("/api/v1/me/purchases").servletPath("/api/v1").with(authentication(member(other))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void collectionDetailPointsOnlyTheBuyerAtTheActivePurchase() throws Exception {
        mvc.perform(get("/api/v1/collections/" + collectionPublicId).servletPath("/api/v1")
                        .with(authentication(member(buyer))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isPurchased").value(true))
                .andExpect(jsonPath("$.purchaseId").value(purchaseId))
                .andExpect(jsonPath("$.canPurchase").value(false))
                .andExpect(jsonPath("$.isLocked").value(true))
                .andExpect(jsonPath("$.title").value("구매한 컬렉션"));
        mvc.perform(get("/api/v1/collections/" + collectionPublicId).servletPath("/api/v1")
                        .with(authentication(member(other))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isPurchased").value(false))
                .andExpect(jsonPath("$.purchaseId").value(nullValue()));
        mvc.perform(get("/api/v1/collections/" + collectionPublicId).servletPath("/api/v1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isPurchased").value(false))
                .andExpect(jsonPath("$.purchaseId").value(nullValue()));

        jdbc.update("UPDATE collections SET title = '수정된 현재 제목', sale_enabled = FALSE WHERE public_id = ?",
                collectionPublicId);
        mvc.perform(get("/api/v1/collections/" + collectionPublicId).servletPath("/api/v1")
                        .with(authentication(member(buyer))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("수정된 현재 제목"))
                .andExpect(jsonPath("$.isPurchased").value(true));
        mvc.perform(get("/api/v1/me/purchases/" + purchaseId + "/snapshot").servletPath("/api/v1")
                        .with(authentication(member(buyer))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("구매 당시 제목"));

        jdbc.update("UPDATE collection_purchases SET status = 'REFUNDED', updated_at = now() WHERE id = ?", purchaseId);
        mvc.perform(get("/api/v1/collections/" + collectionPublicId).servletPath("/api/v1")
                        .with(authentication(member(buyer))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isPurchased").value(false))
                .andExpect(jsonPath("$.purchaseId").value(nullValue()))
                .andExpect(jsonPath("$.isLocked").value(true));
    }

    @Test
    void listsDeletedHiddenAndRefundedPurchasesTogether() throws Exception {
        long deleted = purchase("삭제된 당시 제목", true, false, "ACTIVE", 2100);
        long hidden = purchase("비공개 당시 제목", false, true, "ACTIVE", 2200);
        long refunded = purchase("환불된 당시 제목", false, false, "REFUNDED", 2300);

        mvc.perform(get("/api/v1/me/purchases").servletPath("/api/v1").with(authentication(member(buyer))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[?(@.title == '삭제된 당시 제목')].collectionId", hasItem(notNullValue())))
                .andExpect(jsonPath("$[?(@.title == '비공개 당시 제목')].status", hasItem("ACTIVE")))
                .andExpect(jsonPath("$[?(@.title == '환불된 당시 제목')].status", hasItem("REFUNDED")));
        mvc.perform(get("/api/v1/me/purchases/" + deleted).servletPath("/api/v1").with(authentication(member(buyer))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("삭제된 당시 제목"))
                .andExpect(jsonPath("$.status").value("ACTIVE"));
        mvc.perform(get("/api/v1/me/purchases/" + deleted + "/snapshot").servletPath("/api/v1")
                        .with(authentication(member(buyer))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("삭제된 당시 제목"));
        mvc.perform(get("/api/v1/me/purchases/" + refunded).servletPath("/api/v1").with(authentication(member(buyer))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUNDED"));
        mvc.perform(get("/api/v1/me/purchases/" + refunded + "/snapshot").servletPath("/api/v1")
                        .with(authentication(member(buyer))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PURCHASE_SNAPSHOT_CLOSED"));
        mvc.perform(get("/api/v1/me/purchases/" + hidden + "/snapshot").servletPath("/api/v1")
                        .with(authentication(member(other))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PURCHASE_NOT_FOUND"));
    }

    @Test
    void readsASnapshotWithoutWritingAndRecordsTheFirstOpenOnce() throws Exception {
        String snapshotPath = "/api/v1/me/purchases/" + purchaseId + "/snapshot";
        for (int request = 0; request < 2; request++) {
            mvc.perform(get(snapshotPath).servletPath("/api/v1").with(authentication(member(buyer))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.title").value("구매 당시 제목"))
                    .andExpect(jsonPath("$.placeCount").value(0))
                    .andExpect(jsonPath("$.firstViewedAt").value(nullValue()))
                    .andExpect(jsonPath("$.places").doesNotHaveJsonPath());
        }
        mvc.perform(get(snapshotPath).servletPath("/api/v1").with(authentication(member(other))))
                .andExpect(status().isNotFound());
        mvc.perform(post(snapshotPath + "/open").servletPath("/api/v1")
                        .with(csrf()).with(authentication(member(other))))
                .andExpect(status().isNotFound());
        mvc.perform(post(snapshotPath + "/open").servletPath("/api/v1").with(authentication(member(buyer))))
                .andExpect(status().isForbidden());
        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject(
                "SELECT first_viewed_at FROM collection_purchases WHERE id = ?", Object.class, purchaseId)).isNull();

        mvc.perform(post("/api/v1/me/purchases/" + purchaseId + "/snapshot/open").servletPath("/api/v1")
                        .with(csrf()).with(authentication(member(buyer))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.places").isArray())
                .andExpect(jsonPath("$.firstViewedAt").isNotEmpty());
        var first = jdbc.queryForObject(
                "SELECT first_viewed_at FROM collection_purchases WHERE id = ?", Object.class, purchaseId);

        mvc.perform(post("/api/v1/me/purchases/" + purchaseId + "/snapshot/open").servletPath("/api/v1")
                        .with(csrf()).with(authentication(member(buyer))))
                .andExpect(status().isOk());
        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject(
                "SELECT first_viewed_at FROM collection_purchases WHERE id = ?", Object.class, purchaseId)).isEqualTo(first);
    }

    @Test
    void hidesARefundedSnapshot() throws Exception {
        jdbc.update("UPDATE collection_purchases SET status = 'REFUNDED', updated_at = now() WHERE id = ?", purchaseId);
        mvc.perform(get("/api/v1/me/purchases/" + purchaseId + "/snapshot").servletPath("/api/v1")
                        .with(authentication(member(buyer))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PURCHASE_SNAPSHOT_CLOSED"));
        mvc.perform(post("/api/v1/me/purchases/" + purchaseId + "/snapshot/open").servletPath("/api/v1")
                        .with(csrf()).with(authentication(member(buyer))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PURCHASE_SNAPSHOT_CLOSED"));
    }

    private long purchase(String versionTitle, boolean deleted, boolean hidden, String status, int amount) {
        long collectionId = jdbc.queryForObject("""
                INSERT INTO collections (owner_id, title, visibility, price, sale_enabled, hidden_at, deleted_at)
                VALUES (?, '현재 제목', 'PUBLIC', ?, TRUE,
                    CASE WHEN ? THEN now() ELSE NULL END,
                    CASE WHEN ? THEN now() ELSE NULL END) RETURNING id
                """, Long.class, seller, amount, hidden, deleted);
        if (hidden) {
            jdbc.update("""
                    UPDATE collections
                    SET visibility = 'PRIVATE', price = NULL, sale_enabled = FALSE
                    WHERE id = ?
                    """, collectionId);
        }
        long versionId = jdbc.queryForObject("""
                INSERT INTO collection_versions (
                    collection_id, version_no, title, place_count, pin_color, fingerprint_version, content_fingerprint
                ) VALUES (?, 1, ?, 0, 'GREEN', 1, decode(repeat('cd', 32), 'hex')) RETURNING id
                """, Long.class, collectionId, versionTitle);
        long paymentId = jdbc.queryForObject("""
                INSERT INTO payments (
                    order_id, user_id, purpose, target_id, amount, status, created_at, updated_at
                ) VALUES (?, ?, 'COLLECTION', ?, ?, 'APPROVED', now(), now()) RETURNING id
                """, Long.class, "order-" + UUID.randomUUID(), buyer, collectionId, amount);
        return jdbc.queryForObject("""
                INSERT INTO collection_purchases (
                    collection_id, user_id, seller_id, payment_id, collection_version_id, amount, fee_rate, fee_amount,
                    status, created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, 0.10, ?, ?, now(), now()) RETURNING id
                """, Long.class, collectionId, buyer, seller, paymentId, versionId, amount, amount / 10, status);
    }

    @Test
    void requestsAndReadsTheBuyersRefundWithoutExposingInternalData() throws Exception {
        purchasedAt(NOW.minusDays(1));
        mvc.perform(get(refundPath()).servletPath("/api/v1").with(authentication(member(buyer))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PAID"))
                .andExpect(jsonPath("$.refund").value(nullValue())).andExpect(jsonPath("$.refundable").value(true));

        requestRefund(buyer, "WRONG_PURCHASE").andExpect(status().isOk())
                .andExpect(jsonPath("$.processingStatus").value("REQUESTED"))
                .andExpect(jsonPath("$.refund.detail").value("신청 상세"));

        mvc.perform(get(refundPath()).servletPath("/api/v1").with(authentication(member(buyer))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUND_REQUESTED"))
                .andExpect(jsonPath("$.refundDeadline").value(NOW.plusDays(6).toInstant().toString()))
                .andExpect(jsonPath("$.refundable").value(false))
                .andExpect(jsonPath("$.refund.reason").value("WRONG_PURCHASE"))
                .andExpect(jsonPath("$.refund.rejectReason").value(nullValue()))
                .andExpect(jsonPath("$.paymentKey").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.refund.handledBy").doesNotHaveJsonPath());
    }

    @ParameterizedTest
    @CsvSource({"-1,200", "0,409", "1,409"})
    void usesTheExclusive168HourBoundary(long microsFromDeadline, int expectedStatus) throws Exception {
        purchasedAt(NOW.minusHours(168).minusNanos(microsFromDeadline * 1_000));
        requestRefund(buyer, "DUPLICATE").andExpect(status().is(expectedStatus));
    }

    @ParameterizedTest
    @ValueSource(strings = {"VIEWED", "SETTLED", "REFUNDED", "NOT_APPROVED"})
    void rejectsIneligiblePurchases(String prerequisite) throws Exception {
        purchasedAt(NOW.minusDays(1));
        switch (prerequisite) {
            case "VIEWED" -> jdbc.update("UPDATE collection_purchases SET first_viewed_at = ? WHERE id = ?", NOW, purchaseId);
            case "SETTLED" -> {
                long settlementId = jdbc.queryForObject("""
                        INSERT INTO creator_settlements (creator_id, period_year, period_month, total_sales, total_fee,
                            net_amount, status, created_at, updated_at)
                        VALUES (?, 2026, 11, 1900, 627, 1273, 'PENDING', now(), now()) RETURNING id
                        """, Long.class, seller);
                jdbc.update("UPDATE collection_purchases SET settlement_id = ? WHERE id = ?", settlementId, purchaseId);
            }
            case "REFUNDED" -> jdbc.update("UPDATE collection_purchases SET status = 'REFUNDED' WHERE id = ?", purchaseId);
            case "NOT_APPROVED" -> jdbc.update("UPDATE payments SET status = 'FAILED' WHERE id = ?", paymentId);
            default -> throw new AssertionError(prerequisite);
        }
        requestRefund(buyer, "ETC").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REFUND_BLOCKED"));
    }

    @Test
    void requiresOwnershipValidReasonAndCsrf() throws Exception {
        purchasedAt(NOW.minusDays(1));
        requestRefund(other, "DUPLICATE").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PURCHASE_NOT_FOUND"));
        mvc.perform(get(refundPath()).servletPath("/api/v1").with(authentication(member(other))))
                .andExpect(status().isNotFound());
        requestRefund(buyer, "INVALID").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("환불 사유를 확인해 주세요."));
        mvc.perform(post(refundPath()).servletPath("/api/v1").with(csrf()).with(authentication(member(buyer)))
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("환불 사유는 필수입니다."));
        mvc.perform(post(refundPath()).servletPath("/api/v1").with(csrf()).with(authentication(member(buyer)))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"DUPLICATE\",\"detail\":\"" + "a".repeat(301) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("자세한 내용은 300자 이하여야 합니다."));
        mvc.perform(post(refundPath()).servletPath("/api/v1").with(csrf()).with(authentication(member(buyer)))
                .contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
        mvc.perform(post(refundPath()).servletPath("/api/v1").with(authentication(member(buyer)))
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"DUPLICATE\"}"))
                .andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @CsvSource({"REQUESTED,409", "PROCESSING,409", "CANCEL_UNKNOWN,409", "REJECTED,200", "COMPLETED,403"})
    void appliesTheRefundStateToBothSnapshotRoutes(String refundStatus, int responseStatus) throws Exception {
        purchasedAt(NOW.minusDays(1));
        requestRefund(buyer, "DUPLICATE").andExpect(status().isOk());
        if (!refundStatus.equals("REQUESTED")) {
            long admin = jdbc.queryForObject("""
                    INSERT INTO admins (username, password_hash, role, status)
                    VALUES (?, 'fixture-hash', 'OPERATOR', 'ACTIVE') RETURNING id
                    """, Long.class, "admin-" + UUID.randomUUID());
            jdbc.update("""
                    UPDATE refunds SET status = ?, handled_by = ?, processed_at = ?, reject_reason = ?,
                        completed_at = ? WHERE payment_id = ?
                    """, refundStatus, admin, NOW, refundStatus.equals("REJECTED") ? "반려 사유" : null,
                    refundStatus.equals("COMPLETED") ? NOW : null, paymentId);
            if (refundStatus.equals("COMPLETED")) {
                jdbc.update("UPDATE collection_purchases SET status = 'REFUNDED' WHERE id = ?", purchaseId);
            }
        }

        String path = "/api/v1/me/purchases/" + purchaseId + "/snapshot";
        ResultActions read = mvc.perform(get(path).servletPath("/api/v1").with(authentication(member(buyer))))
                .andExpect(status().is(responseStatus));
        ResultActions open = mvc.perform(post(path + "/open").servletPath("/api/v1").with(csrf())
                .with(authentication(member(buyer))).contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().is(responseStatus));
        if (responseStatus == 409) {
            read.andExpect(jsonPath("$.code").value("REFUND_BLOCKED"));
            open.andExpect(jsonPath("$.code").value("REFUND_BLOCKED"));
        }
        if (refundStatus.equals("REJECTED")) {
            open.andExpect(jsonPath("$.firstViewedAt").value(notNullValue()));
            mvc.perform(get(refundPath()).servletPath("/api/v1").with(authentication(member(buyer))))
                    .andExpect(jsonPath("$.refund.rejectReason").value("반려 사유"));
        }
    }

    private void purchasedAt(OffsetDateTime instant) {
        jdbc.update("UPDATE collection_purchases SET created_at = ? WHERE id = ?", instant, purchaseId);
        jdbc.update("UPDATE payments SET approved_at = ? WHERE id = ?", instant, paymentId);
    }

    private String refundPath() {
        return "/api/v1/purchases/" + purchaseId + "/refunds";
    }

    private ResultActions requestRefund(long userId, String reason) throws Exception {
        return mvc.perform(post(refundPath()).servletPath("/api/v1").with(csrf()).with(authentication(member(userId)))
                .contentType(MediaType.APPLICATION_JSON).content("""
                    {"reason":"%s","detail":"신청 상세"}
                    """.formatted(reason)));
    }

    private long user(String role) {
        String username = role + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        long id = jdbc.queryForObject(
                "INSERT INTO users (username, email) VALUES (?, ?) RETURNING id", Long.class, username,
                username + "@example.com");
        jdbc.update("""
                INSERT INTO user_terms_agreements (user_id, terms_id, agreed_at)
                SELECT ?, id, now() FROM terms WHERE is_required = TRUE
                """, id);
        return id;
    }

    private static UsernamePasswordAuthenticationToken member(long userId) {
        return UsernamePasswordAuthenticationToken.authenticated(
                new LoginUser(userId), null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
    }
}
