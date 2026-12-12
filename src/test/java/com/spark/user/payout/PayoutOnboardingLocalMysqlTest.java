package com.spark.user.payout;

import com.spark.user.auth.LoginJwtTestSupport;
import com.spark.user.payout.stripe.StripeAccountLink;
import com.spark.user.payout.stripe.StripeConnectClient;
import com.spark.user.payout.stripe.StripeConnectedAccount;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@Tag("stripe-local")
@EnabledIf("com.spark.user.payout.PayoutOnboardingLocalMysqlTest#isolatedDatabaseReady")
class PayoutOnboardingLocalMysqlTest {

    private static final String MAPPED_ACCOUNT_ID = "acct_local_double";
    private static final String OTHER_ACCOUNT_ID = "acct_local_other";

    @DynamicPropertySource
    static void isolatedDatabase(DynamicPropertyRegistry registry) {
        LoginJwtTestSupport.registerConnected(registry);
        registry.add(
                "spring.datasource.url",
                () -> "jdbc:mysql://127.0.0.1:13348/member_stripe"
                        + "?serverTimezone=Asia/Seoul&characterEncoding=UTF-8");
        registry.add("spring.datasource.username", () -> "member_stripe");
        registry.add("spring.datasource.password", () -> localValue("DB_PASSWORD"));
        registry.add("STRIPE_SECRET_KEY", () -> "");
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private StripeConnectClient stripeConnectClient;

    private UUID memberUuid;
    private UUID otherUuid;

    @AfterEach
    void deleteFixtures() {
        if (memberUuid != null) {
            jdbcTemplate.update("DELETE FROM member_payout_account WHERE member_uuid = ?", memberUuid.toString());
            jdbcTemplate.update("DELETE FROM member_stripe_account WHERE member_uuid = ?", memberUuid.toString());
            jdbcTemplate.update("DELETE FROM member WHERE member_uuid = ?", memberUuid.toString());
        }
        if (otherUuid != null) {
            jdbcTemplate.update("DELETE FROM member_payout_account WHERE member_uuid = ?", otherUuid.toString());
            jdbcTemplate.update("DELETE FROM member_stripe_account WHERE member_uuid = ?", otherUuid.toString());
            jdbcTemplate.update("DELETE FROM member WHERE member_uuid = ?", otherUuid.toString());
        }
    }

    @Test
    void mappingIsUniqueAndStatusFollowsStripe() throws Exception {
        memberUuid = insertMember("stripeOwner");
        otherUuid = insertMember("stripeOther");
        jdbcTemplate.update(
                "INSERT INTO member_stripe_account (member_uuid, stripe_account_id) VALUES (?, ?)",
                memberUuid.toString(),
                MAPPED_ACCOUNT_ID);
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO member_stripe_account (member_uuid, stripe_account_id) VALUES (?, ?)",
                memberUuid.toString(),
                OTHER_ACCOUNT_ID)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO member_stripe_account (member_uuid, stripe_account_id) VALUES (?, ?)",
                otherUuid.toString(),
                MAPPED_ACCOUNT_ID)).isInstanceOf(DataIntegrityViolationException.class);
        Integer rows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM member_stripe_account WHERE member_uuid = ?",
                Integer.class,
                memberUuid.toString());
        assertThat(rows).isEqualTo(1);

        when(stripeConnectClient.createAccountLink(MAPPED_ACCOUNT_ID, "account_onboarding")).thenReturn(
                new StripeAccountLink("https://connect.stripe.test/setup/example", Instant.parse("2030-01-01T00:05:00Z")));
        when(stripeConnectClient.retrieveAccount(MAPPED_ACCOUNT_ID))
                .thenReturn(StripeConnectedAccount.withoutBankSummary(false, true));
        String authorization = LoginJwtTestSupport.bearer(memberUuid);

        mockMvc.perform(post("/api/v1/users/" + memberUuid + "/payout-account/onboarding-link")
                        .header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"purpose\":\"ONBOARD\"}"))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/v1/users/" + memberUuid + "/payout-account/onboarding-link")
                        .header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"purpose\":\"ONBOARD\"}"))
                .andExpect(status().isCreated());
        mockMvc.perform(get("/api/v1/users/" + memberUuid + "/payout-account/status")
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.registrationStatus").value("INCOMPLETE"));
        mockMvc.perform(get("/api/v1/users/" + otherUuid + "/payout-account/status")
                        .header("Authorization", LoginJwtTestSupport.bearer(otherUuid)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.registrationStatus").value("UNREGISTERED"));

        verify(stripeConnectClient, times(2)).createAccountLink(MAPPED_ACCOUNT_ID, "account_onboarding");
        String storedAccountId = jdbcTemplate.queryForObject(
                "SELECT stripe_account_id FROM member_stripe_account WHERE member_uuid = ?",
                String.class,
                memberUuid.toString());
        assertThat(storedAccountId).isEqualTo(MAPPED_ACCOUNT_ID);
    }

    private UUID insertMember(String nickname) {
        UUID memberUuid = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO member (member_uuid, email, nickname, preferred_language, status) VALUES (?, ?, ?, 'ko', 'ACTIVE')",
                memberUuid.toString(),
                nickname + "@example.com",
                nickname);
        return memberUuid;
    }

    static boolean isolatedDatabaseReady() {
        return !localValue("DB_PASSWORD").isBlank();
    }

    private static String localValue(String key) {
        Path path = Path.of(".env.stripe.local");
        if (!Files.exists(path)) {
            return "";
        }
        try {
            for (String line : Files.readAllLines(path)) {
                if (line.startsWith(key + "=")) {
                    return line.substring(key.length() + 1).trim();
                }
            }
        } catch (Exception exception) {
            return "";
        }
        return "";
    }
}
