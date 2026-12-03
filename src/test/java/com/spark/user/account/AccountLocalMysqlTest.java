package com.spark.user.account;

import com.jayway.jsonpath.JsonPath;
import com.spark.user.auth.LoginJwtTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@Tag("local-mysql")
class AccountLocalMysqlTest {

    private static final String ACCOUNT_NUMBER = "123-456-7890";
    private static final String NEXT_NUMBER = "999-000-1111";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        LoginJwtTestSupport.registerConnected(registry);
        AccountEncryptionTestSupport.register(registry);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private AccountNumberCipher accountNumberCipher;

    private UUID memberUuid;
    private UUID otherUuid;

    @AfterEach
    void deleteFixtures() {
        deleteMember(memberUuid);
        deleteMember(otherUuid);
        memberUuid = null;
        otherUuid = null;
    }

    @Test
    void createListUpdateDeleteAndKeepCipherSecret() throws Exception {
        memberUuid = insertMember("acctOwner");
        String token = LoginJwtTestSupport.bearer(memberUuid);

        mockMvc.perform(get(list(memberUuid)).header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));

        MvcResult created = mockMvc.perform(post(list(memberUuid))
                        .header("Authorization", token)
                        .contentType("application/json")
                        .content(accountJson("홍길동", ACCOUNT_NUMBER, true)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.holderName").value("홍길동"))
                .andExpect(jsonPath("$.defaultAccount").value(true))
                .andExpect(jsonPath("$.accountNumber").doesNotExist())
                .andReturn();
        String createdBody = created.getResponse().getContentAsString();
        assertThat(createdBody).doesNotContain(ACCOUNT_NUMBER);
        String accountId = JsonPath.read(createdBody, "$.accountId");
        assertStoredSecret(accountId, ACCOUNT_NUMBER);

        mockMvc.perform(get(list(memberUuid)).header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].accountId").value(accountId))
                .andExpect(jsonPath("$[0].accountNumber").doesNotExist())
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString(ACCOUNT_NUMBER))));

        String previousCipher = cipher(accountId);
        MvcResult updated = mockMvc.perform(patch(item(memberUuid, accountId))
                        .header("Authorization", token)
                        .contentType("application/json")
                        .content("""
                                {"holderName":"김수정","accountNumber":"%s"}
                                """.formatted(NEXT_NUMBER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.holderName").value("김수정"))
                .andExpect(jsonPath("$.bankName").value("예시은행"))
                .andExpect(jsonPath("$.defaultAccount").value(true))
                .andExpect(jsonPath("$.accountNumber").doesNotExist())
                .andReturn();
        assertThat(updated.getResponse().getContentAsString()).doesNotContain(NEXT_NUMBER);
        assertThat(cipher(accountId)).isNotEqualTo(previousCipher);
        assertStoredSecret(accountId, NEXT_NUMBER);
        assertThat(column(accountId, "holder_name")).isEqualTo("김수정");

        mockMvc.perform(delete(item(memberUuid, accountId)).header("Authorization", token))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        mockMvc.perform(get(list(memberUuid)).header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));
        assertThat(column(accountId, "deleted_at")).isNotNull();
        assertStoredSecret(accountId, NEXT_NUMBER);
    }

    @Test
    void rejectedCallsDoNotChangeStoredAccount() throws Exception {
        memberUuid = insertMember("acctOwner2");
        otherUuid = insertMember("acctOther2");
        String ownerToken = LoginJwtTestSupport.bearer(memberUuid);
        String otherToken = LoginJwtTestSupport.bearer(otherUuid);
        String accountId = createdAccountId(memberUuid, ownerToken, "유지", ACCOUNT_NUMBER, true);
        String foreignId = createdAccountId(otherUuid, otherToken, "타인", NEXT_NUMBER, true);
        String ownCipher = cipher(accountId);
        String foreignCipher = cipher(foreignId);

        mockMvc.perform(patch(item(memberUuid, accountId))
                        .contentType("application/json")
                        .content("""
                                {"holderName":"거절","accountNumber":"000-000-0000"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4103));
        mockMvc.perform(get(list(memberUuid)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4103));
        mockMvc.perform(delete(item(memberUuid, accountId)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4103));
        mockMvc.perform(patch(item(otherUuid, foreignId))
                        .header("Authorization", ownerToken)
                        .contentType("application/json")
                        .content("""
                                {"holderName":"거절"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(4300));
        mockMvc.perform(patch(item(memberUuid, foreignId))
                        .header("Authorization", ownerToken)
                        .contentType("application/json")
                        .content("""
                                {"holderName":"거절","defaultAccount":true,"accountNumber":"000-111-2222"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(4300));
        mockMvc.perform(delete(item(memberUuid, foreignId)).header("Authorization", ownerToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(4300));

        assertThat(column(accountId, "holder_name")).isEqualTo("유지");
        assertThat(cipher(accountId)).isEqualTo(ownCipher);
        assertThat(flag(column(accountId, "is_default"))).isTrue();
        assertThat(column(accountId, "deleted_at")).isNull();
        assertThat(column(foreignId, "holder_name")).isEqualTo("타인");
        assertThat(cipher(foreignId)).isEqualTo(foreignCipher);
        assertThat(column(foreignId, "deleted_at")).isNull();
        assertStoredSecret(accountId, ACCOUNT_NUMBER);
        assertStoredSecret(foreignId, NEXT_NUMBER);
    }

    @Test
    void clearingDefaultLeavesNoActiveDefault() throws Exception {
        memberUuid = insertMember("acctOwner4");
        String token = LoginJwtTestSupport.bearer(memberUuid);
        String accountId = createdAccountId(memberUuid, token, "기본", ACCOUNT_NUMBER, true);

        mockMvc.perform(patch(item(memberUuid, accountId))
                        .header("Authorization", token)
                        .contentType("application/json")
                        .content("""
                                {"defaultAccount":false}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.defaultAccount").value(false))
                .andExpect(jsonPath("$.accountNumber").doesNotExist())
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString(ACCOUNT_NUMBER))));

        Long activeDefaults = jdbcTemplate.queryForObject(
                """
                        SELECT COUNT(*) FROM payout_account
                        WHERE member_uuid = ? AND is_default = 1 AND deleted_at IS NULL
                        """,
                Long.class,
                memberUuid.toString());
        assertThat(activeDefaults).isZero();
        assertStoredSecret(accountId, ACCOUNT_NUMBER);
    }

    @Test
    void deletingDefaultLeavesNoActiveDefault() throws Exception {
        memberUuid = insertMember("acctOwner3");
        String token = LoginJwtTestSupport.bearer(memberUuid);
        String defaultId = createdAccountId(memberUuid, token, "기본", ACCOUNT_NUMBER, true);
        String extraId = createdAccountId(memberUuid, token, "추가", NEXT_NUMBER, false);

        mockMvc.perform(delete(item(memberUuid, defaultId)).header("Authorization", token))
                .andExpect(status().isNoContent());

        Long activeDefaults = jdbcTemplate.queryForObject(
                """
                        SELECT COUNT(*) FROM payout_account
                        WHERE member_uuid = ? AND is_default = 1 AND deleted_at IS NULL
                        """,
                Long.class,
                memberUuid.toString());
        assertThat(activeDefaults).isZero();
        mockMvc.perform(get(list(memberUuid)).header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].accountId").value(extraId))
                .andExpect(jsonPath("$[0].defaultAccount").value(false));
    }

    private void assertStoredSecret(String accountId, String accountNumber) {
        String storedCipher = cipher(accountId);
        String keyId = String.valueOf(column(accountId, "encryption_key_id"));
        assertThat(storedCipher).isNotEqualTo(accountNumber).doesNotContain(accountNumber);
        assertThat(keyId).isEqualTo(AccountEncryptionTestSupport.KEY_ID);
        assertThat(accountNumberCipher.decrypt(storedCipher)).isEqualTo(accountNumber);
        assertThat(String.valueOf(column(accountId, "holder_name"))).doesNotContain(accountNumber);
        assertThat(String.valueOf(column(accountId, "bank_name"))).doesNotContain(accountNumber);
        assertThat(String.valueOf(column(accountId, "bank_code"))).doesNotContain(accountNumber);
    }

    private String createdAccountId(
            UUID userId,
            String authorization,
            String holderName,
            String accountNumber,
            boolean defaultAccount) throws Exception {
        MvcResult created = mockMvc.perform(post(list(userId))
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content(accountJson(holderName, accountNumber, defaultAccount)))
                .andExpect(status().isCreated())
                .andReturn();
        return JsonPath.read(created.getResponse().getContentAsString(), "$.accountId");
    }

    private String cipher(String accountId) {
        return String.valueOf(column(accountId, "account_number_cipher"));
    }

    private Object column(String accountId, String column) {
        return jdbcTemplate.queryForObject(
                "SELECT " + column + " FROM payout_account WHERE account_uuid = ?",
                Object.class,
                accountId);
    }

    private static boolean flag(Object value) {
        if (value instanceof Boolean enabled) {
            return enabled;
        }
        if (value instanceof Number number) {
            return number.intValue() == 1;
        }
        return false;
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

    private void deleteMember(UUID userId) {
        if (userId == null) {
            return;
        }
        jdbcTemplate.update("DELETE FROM payout_account WHERE member_uuid = ?", userId.toString());
        jdbcTemplate.update("DELETE FROM member WHERE member_uuid = ?", userId.toString());
    }

    private static String list(UUID userId) {
        return "/api/v1/users/" + userId + "/account";
    }

    private static String item(UUID userId, String accountId) {
        return list(userId) + "/" + accountId;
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
}
