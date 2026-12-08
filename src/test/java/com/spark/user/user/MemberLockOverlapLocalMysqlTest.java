package com.spark.user.user;

import com.jayway.jsonpath.JsonPath;
import com.spark.user.auth.LoginJwtTestSupport;
import com.spark.user.common.crypto.BCryptOneWayHasher;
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

import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@Tag("local-mysql")
class MemberLockOverlapLocalMysqlTest {

    private static final String PASSWORD = "Password123!";
    private static final String PROOF = "overlap-proof-token";

    @DynamicPropertySource
    static void overlapProperties(DynamicPropertyRegistry registry) {
        LoginJwtTestSupport.registerConnected(registry);
        registry.add(
                "spring.jpa.properties.hibernate.session_factory.statement_inspector",
                MemberRowWritePause.class::getName);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID memberUuid;
    private String email;
    private ExecutorService pool;

    @AfterEach
    void cleanup() {
        MemberRowWritePause.disarm();
        if (pool != null) {
            pool.shutdownNow();
            pool = null;
        }
        if (memberUuid != null) {
            jdbcTemplate.update("DELETE FROM email_challenge WHERE email = ?", email);
            jdbcTemplate.update("DELETE FROM member_credential WHERE member_uuid = ?", memberUuid.toString());
            jdbcTemplate.update("DELETE FROM member WHERE member_uuid = ?", memberUuid.toString());
            memberUuid = null;
        }
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void overlappingProfileUpdateAndWithdrawStayWithdrawn() throws Exception {
        memberUuid = insertMember();
        String token = LoginJwtTestSupport.bearer(memberUuid);
        String originalNickname = jdbcTemplate.queryForObject(
                "SELECT nickname FROM member WHERE member_uuid = ?",
                String.class,
                memberUuid.toString());
        String changedNickname = "lock" + memberUuid.toString().substring(0, 8);
        // 탈퇴가 회원 행을 잠근 뒤에 프로필 수정이 들어오게 한다.
        OverlapOutcome outcome = overlap(
                () -> mockMvc.perform(patch("/api/v1/users/" + memberUuid)
                                .header("Authorization", token)
                                .contentType("application/json")
                                .content("""
                                        {"nickname":"%s"}
                                        """.formatted(changedNickname)))
                        .andReturn(),
                () -> mockMvc.perform(delete("/api/v1/users/" + memberUuid)
                                .header("Authorization", token)
                                .contentType("application/json")
                                .content("""
                                        {"currentPassword":"%s","verificationToken":"%s"}
                                        """.formatted(PASSWORD, PROOF)))
                        .andReturn());

        int patchStatus = outcome.first().getResponse().getStatus();
        int deleteStatus = outcome.second().getResponse().getStatus();
        String status = jdbcTemplate.queryForObject(
                "SELECT status FROM member WHERE member_uuid = ?",
                String.class,
                memberUuid.toString());
        Object withdrawnAt = jdbcTemplate.queryForObject(
                "SELECT withdrawn_at FROM member WHERE member_uuid = ?",
                Object.class,
                memberUuid.toString());
        MvcResult profile = mockMvc.perform(get("/api/v1/users/" + memberUuid)
                        .header("Authorization", token))
                .andReturn();

        String nickname = jdbcTemplate.queryForObject(
                "SELECT nickname FROM member WHERE member_uuid = ?",
                String.class,
                memberUuid.toString());

        assertThat(outcome.lockWaits()).isGreaterThan(0);
        assertThat(deleteStatus).isEqualTo(204);
        assertThat(patchStatus).isEqualTo(401);
        Number patchCode = JsonPath.read(outcome.first().getResponse().getContentAsString(), "$.code");
        assertThat(patchCode.intValue()).isEqualTo(4102);
        assertThat(status).isEqualTo("WITHDRAWN");
        assertThat(withdrawnAt).isNotNull();
        assertThat(nickname).isEqualTo(originalNickname);
        assertThat(profile.getResponse().getStatus()).isEqualTo(401);
        Number readCode = JsonPath.read(profile.getResponse().getContentAsString(), "$.code");
        assertThat(readCode.intValue()).isEqualTo(4102);
    }

    // 탈퇴 UPDATE 직전에 멈춘다. 그 시점은 회원 행 잠금을 이미 가진 뒤다.
    private OverlapOutcome overlap(Callable<MvcResult> profileCall, Callable<MvcResult> withdrawCall)
            throws Exception {
        pool = Executors.newFixedThreadPool(2);
        MemberRowWritePause.arm();
        try {
            Future<MvcResult> withdraw = pool.submit(withdrawCall);
            assertThat(MemberRowWritePause.awaitReached(15)).isTrue();
            Future<MvcResult> profile = pool.submit(profileCall);
            int waits = pollMemberLockWaits(profile, withdraw);
            assertThat(waits).isGreaterThan(0);
            assertThat(profile.isDone()).isFalse();
            assertThat(withdraw.isDone()).isFalse();
            MemberRowWritePause.disarm();
            return new OverlapOutcome(
                    profile.get(20, TimeUnit.SECONDS),
                    withdraw.get(20, TimeUnit.SECONDS),
                    waits);
        } finally {
            MemberRowWritePause.disarm();
        }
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

    private UUID insertMember() {
        UUID uuid = UUID.randomUUID();
        email = "lock-" + uuid.toString().substring(0, 8) + "@example.com";
        String nickname = "lk" + uuid.toString().substring(0, 8);
        jdbcTemplate.update("""
                INSERT INTO member (
                  member_uuid, email, nickname, preferred_language, status, email_verified_at
                ) VALUES (?, ?, ?, 'ko', 'ACTIVE', CURRENT_TIMESTAMP(6))
                """,
                uuid.toString(),
                email,
                nickname);
        jdbcTemplate.update("""
                INSERT INTO member_credential (member_uuid, password_hash)
                VALUES (?, ?)
                """,
                uuid.toString(),
                new BCryptOneWayHasher().hash(PASSWORD));
        LocalDateTime confirmedAt = LocalDateTime.now();
        jdbcTemplate.update("""
                INSERT INTO email_challenge (
                  email, purpose, code_hash, expires_at, consumed_at
                ) VALUES (?, 'WITHDRAW', ?, ?, ?)
                """,
                email,
                new BCryptOneWayHasher().hash(PROOF),
                confirmedAt.plusHours(1),
                confirmedAt);
        return uuid;
    }

    private record OverlapOutcome(MvcResult first, MvcResult second, int lockWaits) {
    }
}
