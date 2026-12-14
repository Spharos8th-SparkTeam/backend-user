package com.spark.user;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("standalone")
class UserServiceApplicationTests {

    @LocalServerPort
    private int port;

    @Test
    void openApiMatchesApiDefinition() throws Exception {
        String body = RestClient.create()
                .get()
                .uri("http://127.0.0.1:" + port + "/v3/api-docs")
                .retrieve()
                .body(String.class);

        assertThat(body).contains(
                "verificationToken",
                "/api/v1/email/verifications",
                "/api/v1/auth/signup",
                "/api/v1/auth/login",
                "/api/v1/auth/social/signup",
                "/api/v1/auth/social/login",
                "/api/v1/auth/logout",
                "/api/v1/auth/refresh",
                "/api/v1/auth/password/reset",
                "/api/v1/auth/password",
                "/api/v1/users/{userId}",
                "/api/v1/users/{userId}/address",
                "/api/v1/users/{userId}/address/{addressId}",
                "/api/v1/users/{userId}/account",
                "/api/v1/users/{userId}/payout-account/onboarding-link",
                "/api/v1/users/{userId}/payout-account/sync",
                "/api/v1/users/{userId}/payout-account/status",
                "/api/v1/users/{userId}/payout-accounts",
                "/api/v1/users/{userId}/payout-accounts/{accountId}",
                "account_onboarding",
                "account_update",
                "VERIFIED",
                "UNREGISTERED",
                "404/4200",
                "404/4201",
                "409/4019",
                "410/4018",
                "502/5020",
                "사용하지 말 것",
                "payout-accounts",
                "회원 정보를 찾을 수 없습니다.",
                "정산 계좌가 등록되어 있지 않습니다.",
                "/api/v1/terms",
                "/api/v1/admin/{userId}");
        assertThat(body).doesNotContain("X-Service-Token");
        assertThat(body).doesNotContain("INTERNAL_SERVICE_TOKEN");
        assertThat(body.replace("tokenized_account_number_deactivated", ""))
                .doesNotContain("account_number");
        assertThat(body).doesNotContain("payout_account_cipher");
        assertThat(body).doesNotContain("/internal/api/v1/");
        assertThat(body).doesNotContain("/snapshot");
        JsonNode paths = new ObjectMapper().readTree(body).path("paths");
        assertThat(paths.path("/api/v1/auth/social/login").path("post").toString())
                .contains("4106", "4107", "5030");
        assertThat(paths.path("/api/v1/auth/social/signup").path("post").toString())
                .contains("4107", "5030");
        JsonNode legacyAccount = paths.path("/api/v1/users/{userId}/account");
        assertThat(legacyAccount.path("get").path("deprecated").asBoolean()).isTrue();
        assertThat(legacyAccount.path("post").path("deprecated").asBoolean()).isTrue();
        assertThat(legacyAccount.path("get").path("responses").has("200")).isFalse();
        assertThat(legacyAccount.path("get").path("responses").has("410")).isTrue();
        assertThat(legacyAccount.path("post").path("responses").has("201")).isFalse();
        assertThat(legacyAccount.path("post").path("responses").has("410")).isTrue();
        JsonNode onboarding = paths.path("/api/v1/users/{userId}/payout-account/onboarding-link").path("post");
        assertThat(onboarding.path("description").asText())
                .contains("sync", "payout-accounts", "409/4019", "UPDATE", "accountId");
        assertThat(onboarding.path("responses").path("201").toString()).contains("account_onboarding", "account_update");
        JsonNode sync = paths.path("/api/v1/users/{userId}/payout-account/sync").path("post");
        assertThat(sync.path("description").asText()).contains("external_accounts", "new", "502/5020");
        assertThat(sync.path("responses").path("200").toString()).contains("VERIFIED", "PENDING");
        assertThat(paths.path("/api/v1/users/{userId}/payout-accounts/{accountId}").path("delete")
                .path("description").asText()).contains("external_accounts", "502/5020");
        assertThat(paths.path("/api/v1/users/{userId}/payout-accounts/{accountId}").path("delete")
                .path("responses").has("204")).isTrue();
        assertThat(paths.path("/api/v1/users/{userId}/payout-account/status").path("get").path("responses")
                .path("200").toString()).contains("UNREGISTERED", "INCOMPLETE", "COMPLETE");
        assertThat(paths.path("/api/v1/users/{userId}/payout-accounts").path("get").path("description").asText())
                .contains("accountId", "stripeAccountId", "externalAccountId");
        assertThat(body).doesNotContain("/api/v1/members");
        assertThat(body).doesNotContain("profile-cards");
        assertThat(body).doesNotContain("/reports");
        assertThat(body).doesNotContain("membership-plans");
    }
}
