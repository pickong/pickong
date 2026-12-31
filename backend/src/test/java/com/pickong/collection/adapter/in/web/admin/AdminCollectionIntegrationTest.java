package com.pickong.collection.adapter.in.web.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pickong.TestcontainersConfiguration;
import com.pickong.collection.application.port.out.CollectionPersistencePort;
import com.pickong.collection.domain.CollectionErrorCode;
import com.pickong.common.error.BusinessException;
import com.pickong.common.security.AdminPrincipal;
import com.pickong.common.security.LoginUser;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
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

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class AdminCollectionIntegrationTest {
    private static final String BASE = "/api/v1";
    private static final String PATH = BASE + "/admin/collections";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired CollectionPersistencePort collections;

    private long owner;
    private long staff;
    private long operator;
    private UUID paid;

    @BeforeEach
    void setUp() {
        owner = jdbc.queryForObject("INSERT INTO users (username, status) VALUES (?, 'ACTIVE') RETURNING id",
                Long.class, username());
        staff = admin("STAFF");
        operator = admin("OPERATOR");
        paid = fixture("홍길동 컬렉션", 500, true);
    }

    @Test
    void listsFiltersAndLoadsDetailsWithAnalyticsSeparatedByRole() throws Exception {
        fixture("홍길동 무료 컬렉션", null, false);
        mvc.perform(get(PATH).servletPath(BASE).param("filter", "PAID").param("q", "홍길동").with(authentication(asAdmin(staff))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value(paid.toString()))
                .andExpect(jsonPath("$.items[0].purchaseCount").value(0))
                .andExpect(jsonPath("$.items[0].salesCount").value(0))
                .andExpect(jsonPath("$.items[0].ratingCount").value(0))
                .andExpect(jsonPath("$.items[0].ratingAverage").value(nullValue()));
        mvc.perform(get(PATH + "/{id}", paid).servletPath(BASE).with(authentication(asAdmin(staff))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.netSales").isEmpty())
                .andExpect(jsonPath("$.places").isEmpty()).andExpect(jsonPath("$.reports").isEmpty());
        mvc.perform(get(PATH + "/{id}", paid).servletPath(BASE).with(authentication(asAdmin(admin("SUPER_ADMIN")))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.netSales").value(0));
        var member = new UsernamePasswordAuthenticationToken(new LoginUser(owner), null,
                List.of(new SimpleGrantedAuthority("ROLE_USER")));
        mvc.perform(get(PATH).servletPath(BASE).with(authentication(member))).andExpect(status().isForbidden());
    }

    @Test
    void listsWithoutQueryAndRejectsInvalidFilterPageAndBody() throws Exception {
        mvc.perform(get(PATH).servletPath(BASE).with(authentication(asAdmin(staff))))
                .andExpect(status().isOk());
        mvc.perform(get(PATH).servletPath(BASE).param("page", "abc").with(authentication(asAdmin(staff))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
        mvc.perform(get(PATH).servletPath(BASE).param("filter", "UNKNOWN").with(authentication(asAdmin(staff))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
        mvc.perform(patch(PATH + "/{id}", paid).servletPath(BASE).with(authentication(asAdmin(staff))).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
    }

    @Test
    void separatesRefundedPurchasesAndRoundsTheAverageToOneDecimal() throws Exception {
        // 구매 3건(별점 4, 5, 5)과 환불 1건 → 전체 구매 4, 판매 3, 평균 4.7이어야 됨
        long collectionId = jdbc.queryForObject("SELECT id FROM collections WHERE public_id = ?", Long.class, paid);
        long versionId = jdbc.queryForObject("""
                INSERT INTO collection_versions (
                    collection_id, version_no, title, place_count, pin_color, fingerprint_version, content_fingerprint
                ) VALUES (?, 1, '판매', 3, 'GREEN', 1, decode(repeat('ab', 32), 'hex')) RETURNING id
                """, Long.class, collectionId);
        purchase(collectionId, versionId, "ACTIVE", 4);
        purchase(collectionId, versionId, "ACTIVE", 5);
        purchase(collectionId, versionId, "ACTIVE", 5);
        purchase(collectionId, versionId, "REFUNDED", null);

        mvc.perform(get(PATH).servletPath(BASE).param("filter", "PAID").param("q", "홍길동").with(authentication(asAdmin(staff))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].purchaseCount").value(4))
                .andExpect(jsonPath("$.items[0].salesCount").value(3))
                .andExpect(jsonPath("$.items[0].ratingCount").value(3))
                .andExpect(jsonPath("$.items[0].ratingAverage").value(4.7));
    }

    @Test
    void hidesRestoresAndAuditsWithoutRestartingSales() throws Exception {
        change(staff, "HIDE", " ").andExpect(status().isBadRequest());
        change(staff, "HIDE", "운영 검토").andExpect(status().isNoContent());
        mvc.perform(get(PATH).servletPath(BASE).param("filter", "HIDDEN").param("q", "홍길동")
                        .with(authentication(asAdmin(staff))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].hidden").value(true))
                .andExpect(jsonPath("$.items[0].saleEnabled").value(false));
        change(staff, "RESTORE", "검토 완료").andExpect(status().isNoContent());
        change(staff, "RESTORE", "중복").andExpect(status().isConflict());
        assertThat(jdbc.queryForList("""
                SELECT l.action_type FROM admin_action_logs l JOIN collections c ON c.id = l.target_id
                WHERE c.public_id = ? AND l.target_type = 'COLLECTION' ORDER BY l.id
                """, String.class, paid)).containsExactly("HIDE_CONTENT", "RESTORE_CONTENT");
        assertThat(jdbc.queryForObject("SELECT sale_enabled FROM collections WHERE public_id = ?", Boolean.class, paid)).isFalse();
    }

    @Test
    void blocksOwnerSaleUntilAnOperatorRemovesTheBlock() throws Exception {
        change(staff, "BLOCK_SALE", "판매 검토").andExpect(status().isForbidden());
        change(operator, "BLOCK_SALE", "판매 검토").andExpect(status().isNoContent());
        assertThatThrownBy(() -> collections.findActiveForUpdate(paid).orElseThrow().configureSale(500, true, 3))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CollectionErrorCode.COLLECTION_SALE_BLOCKED));
        change(operator, "UNBLOCK_SALE", "검토 완료").andExpect(status().isNoContent());
        mvc.perform(get(PATH + "/{id}", paid).servletPath(BASE).with(authentication(asAdmin(operator))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.collection.saleBlocked").value(false))
                .andExpect(jsonPath("$.collection.saleEnabled").value(false));
    }

    private ResultActions change(long adminId, String action, String reason) throws Exception {
        return mvc.perform(patch(PATH + "/{id}", paid).servletPath(BASE).with(authentication(asAdmin(adminId))).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"action":"%s","reason":"%s"}
                        """.formatted(action, reason)));
    }

    // 구매자 한 명의 결제와 구매를 넣고, score가 있으면 별점도 넣음
    private void purchase(long collectionId, long versionId, String status, Integer score) {
        long buyer = jdbc.queryForObject("INSERT INTO users (username, status) VALUES (?, 'ACTIVE') RETURNING id",
                Long.class, username());
        long paymentId = jdbc.queryForObject("""
                INSERT INTO payments (order_id, user_id, purpose, target_id, amount, status, created_at, updated_at)
                VALUES (?, ?, 'COLLECTION', ?, 500, 'APPROVED', now(), now()) RETURNING id
                """, Long.class, "order-" + UUID.randomUUID(), buyer, collectionId);
        jdbc.update("""
                INSERT INTO collection_purchases (
                    collection_id, user_id, seller_id, payment_id, collection_version_id, amount, fee_rate, fee_amount, status, created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, 500, 0.10, 50, ?, now(), now())
                """, collectionId, buyer, owner, paymentId, versionId, status);
        if (score != null) {
            jdbc.update("""
                    INSERT INTO collection_ratings (collection_id, user_id, score, created_at, updated_at)
                    VALUES (?, ?, ?, now(), now())
                    """, collectionId, buyer, score);
        }
    }

    private long admin(String role) {
        return jdbc.queryForObject("""
                INSERT INTO admins (username, password_hash, role, status) VALUES (?, 'test-only', ?, 'ACTIVE') RETURNING id
                """, Long.class, username(), role);
    }

    private UUID fixture(String title, Integer price, boolean saleEnabled) {
        return jdbc.queryForObject("""
                INSERT INTO collections(owner_id, title, visibility, price, sale_enabled)
                VALUES (?, ?, 'PUBLIC', ?, ?) RETURNING public_id
                """, UUID.class, owner, title, price, saleEnabled);
    }

    private static UsernamePasswordAuthenticationToken asAdmin(long id) {
        return new UsernamePasswordAuthenticationToken(new AdminPrincipal(id), null,
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
    }

    private static String username() {
        return "t" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }
}
