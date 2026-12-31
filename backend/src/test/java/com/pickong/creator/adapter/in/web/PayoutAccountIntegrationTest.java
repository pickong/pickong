package com.pickong.creator.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pickong.TestcontainersConfiguration;
import com.pickong.auth.adapter.in.security.AuthCookies;
import com.pickong.auth.application.port.in.TokenUseCase;
import com.pickong.creator.adapter.out.external.crypto.AesGcmEncryptionAdapter;
import com.pickong.creator.adapter.out.external.crypto.PayoutAccountEncryptionProperties;
import com.pickong.creator.application.port.in.PayoutAccountUseCase;
import com.pickong.creator.application.port.in.PayoutAccountUseCase.SaveCommand;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PayoutAccountIntegrationTest {

    private static final String NUMBER = "110123456789";
    private static final String CHANGED = "220987654321";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired TokenUseCase tokens;
    @Autowired PayoutAccountUseCase accounts;
    @Autowired PlatformTransactionManager transactions;

    private long me;
    private long other;
    private Cookie access;
    private Cookie otherAccess;

    @BeforeEach
    void setUp() {
        me = insertUser();
        other = insertUser();
        access = new Cookie(AuthCookies.ACCESS_TOKEN, tokens.issue(me).accessToken());
        otherAccess = new Cookie(AuthCookies.ACCESS_TOKEN, tokens.issue(other).accessToken());
    }

    @AfterEach
    void removeFixtures() {
        jdbc.update("DELETE FROM payout_accounts WHERE user_id IN (?, ?)", me, other);
        jdbc.update("DELETE FROM refresh_tokens WHERE user_id IN (?, ?)", me, other);
        jdbc.update("DELETE FROM users WHERE id IN (?, ?)", me, other);
    }

    @Test
    void overviewReturnsNullForAnUnregisteredAccountAndMasksARegisteredAccount() throws Exception {
        mvc.perform(get("/api/v1/me/creator").servletPath("/api/v1").cookie(access))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.account").value(nullValue()));

        accounts.save(me, new SaveCommand("국민은행", NUMBER, "홍길동"));
        mvc.perform(get("/api/v1/me/creator").servletPath("/api/v1").cookie(access))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.account.accountNumberMasked").value("********6789"))
                .andExpect(jsonPath("$.account.accountNumber").doesNotExist());
    }

    @Test
    void registersMasksAndReplacesTheOnlyAccount() throws Exception {
        mvc.perform(get("/api/v1/me/creator/payout-account").servletPath("/api/v1").cookie(access))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PAYOUT_ACCOUNT_NOT_FOUND"));

        putAccount(access, body("국민은행", NUMBER, " 홍길동 "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bank").value("국민은행"))
                .andExpect(jsonPath("$.accountNumberMasked").value("********6789"))
                .andExpect(jsonPath("$.holder").value("홍길동"))
                .andExpect(jsonPath("$.updatedAt").isNotEmpty())
                .andExpect(jsonPath("$.accountNumber").doesNotExist());

        OffsetDateTime created = timestamp("created_at");
        OffsetDateTime updated = timestamp("updated_at");
        byte[] firstIv = bytes("account_number_iv");
        assertStoredSecretIsNotPlaintext(NUMBER);
        Thread.sleep(5);

        putAccount(access, body("신한은행", CHANGED, "김정산"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bank").value("신한은행"))
                .andExpect(jsonPath("$.accountNumberMasked").value("********4321"))
                .andExpect(jsonPath("$.holder").value("김정산"));

        assertThat(count(me)).isEqualTo(1);
        assertThat(timestamp("created_at")).isEqualTo(created);
        assertThat(timestamp("updated_at")).isAfter(updated);
        assertThat(bytes("account_number_iv")).isNotEqualTo(firstIv);
        assertStoredSecretIsNotPlaintext(CHANGED);
        assertThat(jdbc.queryForList("""
                SELECT column_name FROM information_schema.columns
                 WHERE table_name = 'payout_accounts' AND column_name LIKE '%resident%'
                """)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM creators WHERE user_id = ?", Long.class, me)).isZero();

        mvc.perform(get("/api/v1/me/creator/payout-account").servletPath("/api/v1").queryParam("userId", Long.toString(other))
                        .cookie(access))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accountNumberMasked").value("********4321"));
        mvc.perform(get("/api/v1/me/creator/payout-account").servletPath("/api/v1").cookie(otherAccess))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PAYOUT_ACCOUNT_NOT_FOUND"));
    }

    @Test
    void suspendedCreatorCanChangeAccountWithoutRestoringQualification() throws Exception {
        long admin = jdbc.queryForObject("INSERT INTO admins(username,password_hash,role,status) VALUES (?,'fixture','OPERATOR','ACTIVE') RETURNING id",
                Long.class, "pa-" + UUID.randomUUID());
        long grade = jdbc.queryForObject("INSERT INTO creator_grades(name,fee_rate) VALUES (?,0.10) RETURNING id",
                Long.class, "fixture-" + UUID.randomUUID().toString().substring(0, 8));
        long application = jdbc.queryForObject("INSERT INTO creator_applications(user_id,category,intro,plan,status,reviewed_at,reviewer_admin_id) "
                + "VALUES (?,'CAFE','intro','plan','APPROVED',now(),?) RETURNING id", Long.class, me, admin);
        jdbc.update("INSERT INTO creators(user_id,approved_application_id,grade_id,status,approved_at) VALUES (?,?,?,'SUSPENDED',now())",
                me, application, grade);

        try {
            putAccount(access, body("국민은행", NUMBER, "이름")).andExpect(status().isOk());
            putAccount(access, body("신한은행", CHANGED, "이름")).andExpect(status().isOk());
            mvc.perform(get("/api/v1/me/creator").servletPath("/api/v1").cookie(access))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("SUSPENDED"))
                    .andExpect(jsonPath("$.account.accountNumberMasked").value("********4321"));
        } finally {
            jdbc.update("DELETE FROM creators WHERE user_id = ?", me);
            jdbc.update("DELETE FROM creator_applications WHERE id = ?", application);
            jdbc.update("DELETE FROM creator_grades WHERE id = ?", grade);
            jdbc.update("DELETE FROM admins WHERE id = ?", admin);
        }
    }

    @Test
    void concurrentFirstSavesLeaveOneRow() throws Exception {
        raceAccountWrites();
        assertThat(count(me)).isEqualTo(1);
        assertConsistentAccount();
    }

    @Test
    void concurrentChangesKeepOneCoherentAccountAndOriginalCreationTime() throws Exception {
        accounts.save(me, new SaveCommand("국민은행", NUMBER, "초기"));
        var createdAt = timestamp("created_at");
        raceAccountWrites();
        assertThat(count(me)).isEqualTo(1);
        assertThat(timestamp("created_at")).isEqualTo(createdAt);
        assertConsistentAccount();
    }

    @Test
    void outerRollbackDoesNotKeepAccountChanges() {
        accounts.save(me, new SaveCommand("국민은행", NUMBER, "초기"));
        byte[] ciphertext = bytes("account_number_ciphertext");
        byte[] iv = bytes("account_number_iv");

        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            accounts.save(me, new SaveCommand("우리은행", CHANGED, "변경"));
            status.setRollbackOnly();
        });

        assertThat(bytes("account_number_ciphertext")).isEqualTo(ciphertext);
        assertThat(bytes("account_number_iv")).isEqualTo(iv);
        assertThat(accounts.get(me).accountNumberMasked()).isEqualTo("********6789");
    }

    private void raceAccountWrites() throws Exception {
        var start = new CyclicBarrier(2);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<?> first = executor.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return accounts.save(me, new SaveCommand("국민은행", "1000000001", "하나"));
            });
            Future<?> second = executor.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return accounts.save(me, new SaveCommand("우리은행", "1000000002", "둘"));
            });
            first.get(20, TimeUnit.SECONDS);
            second.get(20, TimeUnit.SECONDS);
        }
    }

    private void assertConsistentAccount() {
        var stored = accounts.get(me);
        assertThat(java.util.List.of(stored.bank(), stored.accountNumberMasked(), stored.holder()))
                .isIn(java.util.List.of("국민은행", "******0001", "하나"),
                        java.util.List.of("우리은행", "******0002", "둘"));
    }

    @ParameterizedTest
    @CsvSource({
            "국민,110123456789,홍길동",
            "국민은행,123456789,홍길동",
            "국민은행,110123456789012345,홍길동",
            "국민은행,110-123456789,홍길동",
            "국민은행,110123456789,",
            "국민은행,110123456789,aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
    })
    void rejectsInvalidInput(String bank, String number, String holder) throws Exception {
        putAccount(access, body(bank, number, holder))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
        assertThat(count(me)).isZero();
    }

    @Test
    void rejectsUnreadablePayoutBody() throws Exception {
        putAccount(access, "{")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."));
        assertThat(count(me)).isZero();
    }

    @Test
    void requiresAuthenticationAndCsrf() throws Exception {
        mvc.perform(get("/api/v1/me/creator/payout-account").servletPath("/api/v1"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mvc.perform(put("/api/v1/me/creator/payout-account").servletPath("/api/v1").cookie(access)
                        .contentType(MediaType.APPLICATION_JSON).content(body("국민은행", NUMBER, "홍길동")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("INVALID_CSRF_TOKEN"));
    }

    @Test
    void corruptedCiphertextFailsWithoutReturningPlaintext() throws Exception {
        accounts.save(me, new SaveCommand("국민은행", NUMBER, "홍길동"));
        jdbc.update("UPDATE payout_accounts SET account_number_ciphertext = ? WHERE user_id = ?", new byte[] {1, 2, 3}, me);

        mvc.perform(get("/api/v1/me/creator/payout-account").servletPath("/api/v1").cookie(access))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("PAYOUT_ACCOUNT_UNAVAILABLE"))
                .andExpect(jsonPath("$.message").value("정산 계좌를 처리할 수 없습니다."));
        mvc.perform(get("/api/v1/me/creator").servletPath("/api/v1").cookie(access))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("PAYOUT_ACCOUNT_UNAVAILABLE"));
    }

    @Test
    void ciphertextEncryptedWithAnotherKeyReturns500OnBothEndpoints() throws Exception {
        accounts.save(me, new SaveCommand("국민은행", NUMBER, "이름"));
        String otherKey = Base64.getEncoder().encodeToString(new byte[32]);
        var encrypted = new AesGcmEncryptionAdapter(new PayoutAccountEncryptionProperties(otherKey)).encrypt(NUMBER);
        jdbc.update("UPDATE payout_accounts SET account_number_ciphertext = ?, account_number_iv = ? WHERE user_id = ?",
                encrypted.value(), encrypted.iv(), me);
        for (String path : java.util.List.of("/api/v1/me/creator", "/api/v1/me/creator/payout-account")) {
            mvc.perform(get(path).servletPath("/api/v1").cookie(access))
                    .andExpect(status().isInternalServerError())
                    .andExpect(jsonPath("$.code").value("PAYOUT_ACCOUNT_UNAVAILABLE"));
        }
    }

    private org.springframework.test.web.servlet.ResultActions putAccount(Cookie cookie, String json) throws Exception {
        return mvc.perform(put("/api/v1/me/creator/payout-account").servletPath("/api/v1").with(csrf()).cookie(cookie)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private void assertStoredSecretIsNotPlaintext(String number) {
        byte[] ciphertext = bytes("account_number_ciphertext");
        assertThat(ciphertext).isNotEmpty().isNotEqualTo(number.getBytes(StandardCharsets.UTF_8));
        assertThat(new String(ciphertext, StandardCharsets.UTF_8)).doesNotContain(number);
        assertThat(bytes("account_number_iv")).hasSize(12);
    }

    private byte[] bytes(String column) {
        return jdbc.queryForObject("SELECT " + column + " FROM payout_accounts WHERE user_id = ?", byte[].class, me);
    }

    private OffsetDateTime timestamp(String column) {
        return jdbc.queryForObject("SELECT " + column + " FROM payout_accounts WHERE user_id = ?", OffsetDateTime.class, me);
    }

    private long count(long userId) {
        return jdbc.queryForObject("SELECT count(*) FROM payout_accounts WHERE user_id = ?", Long.class, userId);
    }

    private long insertUser() {
        return jdbc.queryForObject("""
                INSERT INTO users (username, display_name) VALUES (?, '계좌 테스트') RETURNING id
                """, Long.class, "pa" + UUID.randomUUID().toString().replace("-", "").substring(0, 8));
    }

    private static String body(String bank, String number, String holder) {
        return "{\"bank\":" + json(bank) + ",\"accountNumber\":" + json(number) + ",\"holder\":" + json(holder) + "}";
    }

    private static String json(String value) {
        if (value == null) {
            return "null";
        }
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
}
