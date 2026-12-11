package com.spark.user.address;

import com.jayway.jsonpath.JsonPath;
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

import java.util.List;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@Tag("local-mysql")
class AddressOverlapLocalMysqlTest {

    @DynamicPropertySource
    static void overlapProperties(DynamicPropertyRegistry registry) {
        LoginJwtTestSupport.registerConnected(registry);
        registry.add(
                "spring.jpa.properties.hibernate.session_factory.statement_inspector",
                AddressOverlapPause.class::getName);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID memberUuid;
    private ExecutorService pool;

    @AfterEach
    void cleanup() {
        AddressOverlapPause.disarm();
        if (pool != null) {
            pool.shutdownNow();
            pool = null;
        }
        if (memberUuid != null) {
            jdbcTemplate.update("DELETE FROM shipping_address WHERE member_uuid = ?", memberUuid.toString());
            jdbcTemplate.update("DELETE FROM member WHERE member_uuid = ?", memberUuid.toString());
            memberUuid = null;
        }
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void overlappingPatchAndDeleteKeepDeletedAt() throws Exception {
        memberUuid = insertMember("overlapPatch");
        String token = LoginJwtTestSupport.bearer(memberUuid);
        String addressId = createdAddressId(token, "겹침", false);
        OverlapOutcome outcome = overlap(
                AddressOverlapPause.Target.UPDATE,
                () -> mockMvc.perform(patch("/api/v1/users/" + memberUuid + "/address/" + addressId)
                                .header("Authorization", token)
                                .contentType("application/json")
                                .content("""
                                        {"recipientName":"수정겹침"}
                                        """))
                        .andReturn(),
                () -> mockMvc.perform(delete("/api/v1/users/" + memberUuid + "/address/" + addressId)
                                .header("Authorization", token))
                        .andReturn());
        int patchStatus = outcome.first().getResponse().getStatus();
        int deleteStatus = outcome.second().getResponse().getStatus();
        String recipientName = String.valueOf(column(addressId, "recipient_name"));

        assertThat(outcome.lockWaits()).isGreaterThan(0);
        assertThat(deleteStatus).isEqualTo(204);
        if (patchStatus == 400) {
            Number code = JsonPath.read(outcome.first().getResponse().getContentAsString(), "$.code");
            assertThat(code.intValue()).isEqualTo(4000);
            assertThat(recipientName).isEqualTo("겹침");
        } else {
            assertThat(patchStatus).isEqualTo(200);
            assertThat(recipientName).isEqualTo("수정겹침");
        }
        assertThat(column(addressId, "deleted_at")).isNotNull();
        String list = mockMvc.perform(get("/api/v1/users/" + memberUuid + "/address")
                        .header("Authorization", token))
                .andReturn()
                .getResponse()
                .getContentAsString();
        int length = JsonPath.read(list, "$.length()");
        assertThat(length).isZero();
        assertThat(list).doesNotContain(addressId);
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void overlappingDefaultCreatesLeaveOneActiveDefault() throws Exception {
        memberUuid = insertMember("overlapPost");
        String token = LoginJwtTestSupport.bearer(memberUuid);
        OverlapOutcome outcome = overlap(
                AddressOverlapPause.Target.INSERT,
                () -> mockMvc.perform(post("/api/v1/users/" + memberUuid + "/address")
                                .header("Authorization", token)
                                .contentType("application/json")
                                .content(addressJson("동시하나", true)))
                        .andReturn(),
                () -> mockMvc.perform(post("/api/v1/users/" + memberUuid + "/address")
                                .header("Authorization", token)
                                .contentType("application/json")
                                .content(addressJson("동시둘", true)))
                        .andReturn());
        int firstStatus = outcome.first().getResponse().getStatus();
        int secondStatus = outcome.second().getResponse().getStatus();
        Long rows = count(
                "SELECT COUNT(*) FROM shipping_address WHERE member_uuid = ? AND deleted_at IS NULL");
        Long activeDefaults = count("""
                SELECT COUNT(*) FROM shipping_address
                WHERE member_uuid = ? AND is_default = 1 AND deleted_at IS NULL
                """);

        assertThat(outcome.lockWaits()).isGreaterThan(0);
        assertThat(firstStatus).isEqualTo(201);
        assertThat(secondStatus).isEqualTo(201);
        assertThat(rows).isEqualTo(2L);
        assertThat(activeDefaults).isOne();
        List<String> names = jdbcTemplate.queryForList(
                """
                        SELECT recipient_name FROM shipping_address
                        WHERE member_uuid = ? AND deleted_at IS NULL
                        """,
                String.class,
                memberUuid.toString());
        assertThat(names).containsExactlyInAnyOrder("동시하나", "동시둘");
    }

    private OverlapOutcome overlap(
            AddressOverlapPause.Target target,
            Callable<MvcResult> firstCall,
            Callable<MvcResult> secondCall) throws Exception {
        pool = Executors.newFixedThreadPool(2);
        AddressOverlapPause.arm(target);
        Future<MvcResult> first = pool.submit(firstCall);
        Future<MvcResult> second = pool.submit(secondCall);
        int waits;
        try {
            // 한쪽 DML 직전에 멈춰 다른 트랜잭션이 같은 회원 행에서 기다리게 한다.
            assertThat(AddressOverlapPause.awaitReached(15)).isTrue();
            waits = pollMemberLockWaits(first, second);
            assertThat(waits).isGreaterThan(0);
            assertThat(first.isDone()).isFalse();
            assertThat(second.isDone()).isFalse();
        } finally {
            AddressOverlapPause.disarm();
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

    private String createdAddressId(String authorization, String recipientName, boolean defaultAddress)
            throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/users/" + memberUuid + "/address")
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content(addressJson(recipientName, defaultAddress)))
                .andReturn();
        assertThat(created.getResponse().getStatus()).isEqualTo(201);
        return JsonPath.read(created.getResponse().getContentAsString(), "$.addressId");
    }

    private Object column(String addressId, String column) {
        return jdbcTemplate.queryForObject(
                "SELECT " + column + " FROM shipping_address WHERE address_uuid = ?",
                Object.class,
                addressId);
    }

    private UUID insertMember(String nickname) {
        UUID uuid = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO member (
                  member_uuid, email, nickname, preferred_language, status, email_verified_at
                ) VALUES (?, ?, ?, 'ko', 'ACTIVE', CURRENT_TIMESTAMP(6))
                """,
                uuid.toString(),
                "address-" + uuid.toString().substring(0, 8) + "@example.com",
                nickname + uuid.toString().substring(0, 4));
        return uuid;
    }

    private static String addressJson(String recipientName, boolean defaultAddress) {
        return """
                {
                  "recipientName": "%s",
                  "phoneNumber": "010-0000-0000",
                  "addressLine": "서울시 중구 세종대로 110",
                  "addressDetail": "1층",
                  "city": "서울",
                  "adminArea": "서울특별시",
                  "postcode": "04524",
                  "country": "KR",
                  "defaultAddress": %s
                }
                """.formatted(recipientName, defaultAddress);
    }

    private record OverlapOutcome(MvcResult first, MvcResult second, int lockWaits) {
    }
}
