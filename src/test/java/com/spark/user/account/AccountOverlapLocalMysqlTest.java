package com.spark.user.account;

import com.spark.user.auth.LoginJwtTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@Tag("local-mysql")
class AccountOverlapLocalMysqlTest {

    @DynamicPropertySource
    static void overlapProperties(DynamicPropertyRegistry registry) {
        LoginJwtTestSupport.registerConnected(registry);
        AccountEncryptionTestSupport.register(registry);
        registry.add(
                "spring.jpa.properties.hibernate.session_factory.statement_inspector",
                AccountOverlapPause.class::getName);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID memberUuid;
    private ExecutorService pool;

    @AfterEach
    void cleanup() {
        AccountOverlapPause.disarm();
        if (pool != null) {
            pool.shutdownNow();
            pool = null;
        }
        if (memberUuid != null) {
            jdbcTemplate.update("DELETE FROM payout_account WHERE member_uuid = ?", memberUuid.toString());
            jdbcTemplate.update("DELETE FROM member WHERE member_uuid = ?", memberUuid.toString());
            memberUuid = null;
        }
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void overlappingDefaultCreatesLeaveOneActiveDefault() throws Exception {
        memberUuid = insertMember("acctPost");
        String token = LoginJwtTestSupport.bearer(memberUuid);
        OverlapOutcome outcome = overlap(
                AccountOverlapPause.Target.INSERT,
                () -> mockMvc.perform(post("/api/v1/users/" + memberUuid + "/account")
                                .header("Authorization", token)
                                .contentType("application/json")
                                .content(accountJson("동시하나", "111-000-0001", true)))
                        .andReturn(),
                () -> mockMvc.perform(post("/api/v1/users/" + memberUuid + "/account")
                                .header("Authorization", token)
                                .contentType("application/json")
                                .content(accountJson("동시둘", "111-000-0002", true)))
                        .andReturn());

        assertThat(outcome.lockWaits()).isGreaterThan(0);
        assertThat(outcome.first().getResponse().getStatus()).isEqualTo(201);
        assertThat(outcome.second().getResponse().getStatus()).isEqualTo(201);
        assertThat(count("""
                SELECT COUNT(*) FROM payout_account
                WHERE member_uuid = ? AND deleted_at IS NULL
                """)).isEqualTo(2L);
        assertThat(count("""
                SELECT COUNT(*) FROM payout_account
                WHERE member_uuid = ? AND is_default = 1 AND deleted_at IS NULL
                """)).isOne();
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void overlappingDefaultUpdatesLeaveOneActiveDefault() throws Exception {
        memberUuid = insertMember("acctPatch");
        String token = LoginJwtTestSupport.bearer(memberUuid);
        String firstId = createdAccountId(token, "첫번째", "222-000-0001", true);
        String secondId = createdAccountId(token, "두번째", "222-000-0002", false);
        OverlapOutcome outcome = overlap(
                AccountOverlapPause.Target.UPDATE,
                () -> mockMvc.perform(patch("/api/v1/users/" + memberUuid + "/account/" + secondId)
                                .header("Authorization", token)
                                .contentType("application/json")
                                .content("""
                                        {"defaultAccount":true}
                                        """))
                        .andReturn(),
                () -> mockMvc.perform(patch("/api/v1/users/" + memberUuid + "/account/" + firstId)
                                .header("Authorization", token)
                                .contentType("application/json")
                                .content("""
                                        {"holderName":"겹침유지","defaultAccount":true}
                                        """))
                        .andReturn());

        assertThat(outcome.lockWaits()).isGreaterThan(0);
        assertThat(outcome.first().getResponse().getStatus()).isEqualTo(200);
        assertThat(outcome.second().getResponse().getStatus()).isEqualTo(200);
        assertThat(count("""
                SELECT COUNT(*) FROM payout_account
                WHERE member_uuid = ? AND is_default = 1 AND deleted_at IS NULL
                """)).isOne();
        assertThat(outcome.first().getResponse().getContentAsString()).doesNotContain("222-000-0001");
        assertThat(outcome.second().getResponse().getContentAsString()).doesNotContain("222-000-0002");
    }

    private OverlapOutcome overlap(
            AccountOverlapPause.Target target,
            Callable<MvcResult> firstCall,
            Callable<MvcResult> secondCall) throws Exception {
        pool = Executors.newFixedThreadPool(2);
        AccountOverlapPause.arm(target);
        Future<MvcResult> first = pool.submit(firstCall);
        Future<MvcResult> second = pool.submit(secondCall);
        int waits;
        try {
            assertThat(AccountOverlapPause.awaitReached(15)).isTrue();
            waits = pollMemberLockWaits(first, second);
            assertThat(waits).isGreaterThan(0);
            assertThat(first.isDone()).isFalse();
            assertThat(second.isDone()).isFalse();
        } finally {
            AccountOverlapPause.disarm();
        }
        return new OverlapOutcome(
                first.get(20, TimeUnit.SECONDS),
                second.get(20, TimeUnit.SECONDS),
                waits);
    }

    private int pollMemberLockWaits(Future<?> first, Future<?> second) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        int waits = 0;
        while (System.nanoTime() < deadline) {
            if (first.isDone() || second.isDone()) {
                return waits;
            }
            waits = memberLockWaits();
            if (waits > 0) {
                return waits;
            }
            Thread.sleep(50);
        }
        return waits;
    }

    private int memberLockWaits() {
        Integer waits = jdbcTemplate.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM performance_schema.data_locks
                        WHERE LOWER(OBJECT_SCHEMA) = LOWER(DATABASE())
                          AND LOWER(OBJECT_NAME) = 'member'
                          AND LOCK_STATUS = 'WAITING'
                        """,
                Integer.class);
        return waits == null ? 0 : waits;
    }

    private Long count(String sql) {
        return jdbcTemplate.queryForObject(sql, Long.class, memberUuid.toString());
    }

    private String createdAccountId(String authorization, String holderName, String accountNumber, boolean defaultAccount)
            throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/users/" + memberUuid + "/account")
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content(accountJson(holderName, accountNumber, defaultAccount)))
                .andReturn();
        assertThat(created.getResponse().getStatus()).isEqualTo(201);
        return com.jayway.jsonpath.JsonPath.read(created.getResponse().getContentAsString(), "$.accountId");
    }

    private UUID insertMember(String nickname) {
        UUID uuid = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO member (
                  member_uuid, email, nickname, preferred_language, status, email_verified_at
                ) VALUES (?, ?, ?, 'ko', 'ACTIVE', CURRENT_TIMESTAMP(6))
                """,
                uuid.toString(),
                "account-" + uuid.toString().substring(0, 8) + "@example.com",
                nickname + uuid.toString().substring(0, 4));
        return uuid;
    }

    private static String accountJson(String holderName, String accountNumber, boolean defaultAccount) {
        return """
                {
                  "holderName": "%s",
                  "bankName": "예시은행",
                  "bankCode": "000",
                  "accountNumber": "%s",
                  "defaultAccount": %s
                }
                """.formatted(holderName, accountNumber, defaultAccount);
    }

    private record OverlapOutcome(MvcResult first, MvcResult second, int lockWaits) {
    }
}
