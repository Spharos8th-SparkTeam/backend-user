package com.spark.user;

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
    void openApiMatchesApiDefinition() {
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
                "409/4016",
                "502/5020",
                "회원 정보를 찾을 수 없습니다.",
                "정산 계좌가 등록되어 있지 않습니다.",
                "/api/v1/terms",
                "/api/v1/admin/{userId}");
        assertThat(body).doesNotContain("X-Service-Token");
        assertThat(body).doesNotContain("INTERNAL_SERVICE_TOKEN");
        assertThat(body).doesNotContain("account_number");
        assertThat(body).doesNotContain("payout_account_cipher");
        assertThat(body).doesNotContain("/internal/api/v1/");
        assertThat(body).doesNotContain("4106");
        assertThat(body).doesNotContain("/api/v1/members");
        assertThat(body).doesNotContain("profile-cards");
        assertThat(body).doesNotContain("/reports");
        assertThat(body).doesNotContain("membership-plans");
    }
}
