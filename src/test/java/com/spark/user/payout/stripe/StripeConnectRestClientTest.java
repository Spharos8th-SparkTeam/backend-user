package com.spark.user.payout.stripe;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class StripeConnectRestClientTest {

    private static final String RETURN_URL = "http://127.0.0.1:3000/mypage/accounts";
    private static final String REFRESH_URL = "http://127.0.0.1:3000/mypage/accounts?stripe=refresh";

    @Test
    void emptySecretDoesNotCallStripe() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.stripe.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        StripeConnectRestClient client = client(builder, "");

        assertThatThrownBy(() -> client.createAccountLink("acct_test_double", "account_onboarding"))
                .isInstanceOf(StripeConnectException.class)
                .hasMessage("stripe connect request failed");
        server.verify();
    }

    @Test
    void createsExpressAccountWithoutBankNumber() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.stripe.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        StripeConnectRestClient client = client(builder, "local-test-secret");
        UUID memberUuid = UUID.fromString("11111111-1111-4111-8111-111111111111");
        server.expect(requestTo("https://api.stripe.test/v2/core/accounts"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Stripe-Version", "2026-11-18.preview"))
                .andExpect(header("Idempotency-Key", "payout-acct-" + memberUuid))
                .andExpect(content().string(containsString("\"dashboard\":\"express\"")))
                .andExpect(content().string(containsString("\"country\":\"us\"")))
                .andExpect(content().string(containsString("\"currency\":\"usd\"")))
                .andExpect(content().string(not(containsString("account_number"))))
                .andExpect(content().string(not(containsString("\"country\":\"kr\""))))
                .andRespond(withSuccess("{\"id\":\"acct_created_double\"}", MediaType.APPLICATION_JSON));

        String accountId = client.createExpressAccount(memberUuid, "seller@example.com", "seller");

        assertThat(accountId).isEqualTo("acct_created_double");
        server.verify();
    }

    @Test
    void createsOnboardingLinkWithoutExposingFailureBody() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.stripe.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        StripeConnectRestClient client = client(builder, "local-test-secret");
        server.expect(requestTo("https://api.stripe.test/v2/core/account_links"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Stripe-Version", "2026-11-18.preview"))
                .andExpect(content().string(containsString("\"account\":\"acct_test_double\"")))
                .andExpect(content().string(containsString("\"type\":\"account_onboarding\"")))
                .andExpect(content().string(containsString(
                        "\"account_onboarding\":{\"return_url\":\"" + RETURN_URL + "\","
                                + "\"refresh_url\":\"" + REFRESH_URL + "\"}")))
                .andExpect(content().string(not(containsString("/v1/account_links"))))
                .andRespond(withSuccess(
                        "{\"url\":\"https://connect.stripe.test/setup/example\","
                                + "\"expires_at\":\"2030-01-01T00:05:00.000Z\"}",
                        MediaType.APPLICATION_JSON));

        StripeAccountLink link = client.createAccountLink("acct_test_double", "account_onboarding");

        assertThat(link.url()).isEqualTo("https://connect.stripe.test/setup/example");
        assertThat(link.expiresAt()).isEqualTo(Instant.parse("2030-01-01T00:05:00.000Z"));
        server.verify();
    }

    @Test
    void createsUpdateLinkOnlyForTheUpdateType() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.stripe.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        StripeConnectRestClient client = client(builder, "local-test-secret");
        server.expect(requestTo("https://api.stripe.test/v2/core/account_links"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Stripe-Version", "2026-11-18.preview"))
                .andExpect(content().string(containsString("\"type\":\"account_update\"")))
                .andExpect(content().string(containsString(
                        "\"account_update\":{\"return_url\":\"" + RETURN_URL + "\","
                                + "\"refresh_url\":\"" + REFRESH_URL + "\"}")))
                .andRespond(withSuccess(
                        "{\"url\":\"https://connect.stripe.test/setup/update\","
                                + "\"expires_at\":\"2030-01-01T00:05:00Z\"}",
                        MediaType.APPLICATION_JSON));

        StripeAccountLink link = client.createAccountLink("acct_test_double", "account_update");

        assertThat(link.url()).isEqualTo("https://connect.stripe.test/setup/update");
        assertThatThrownBy(() -> client.createAccountLink("acct_test_double", "account_onboarding_again"))
                .isInstanceOf(StripeConnectException.class);
        server.verify();
    }

    @Test
    void readsV2AccountWithoutInventingBankAccounts() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.stripe.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        StripeConnectRestClient client = client(builder, "local-test-secret");
        server.expect(requestTo(containsString("/v2/core/accounts/acct_test_double")))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Stripe-Version", "2026-11-18.preview"))
                .andExpect(requestTo(containsString("configuration.recipient")))
                .andExpect(requestTo(containsString("requirements")))
                .andExpect(requestTo(containsString("identity")))
                .andExpect(requestTo(containsString("defaults")))
                .andExpect(requestTo(not(containsString("/v1/accounts/"))))
                .andRespond(withSuccess(
                        "{\"id\":\"acct_test_double\","
                                + "\"configuration\":{\"recipient\":{\"capabilities\":{\"stripe_balance\":"
                                + "{\"stripe_transfers\":{\"status\":\"active\"}}},"
                                + "\"account_number\":\"000123456789\"}},"
                                + "\"requirements\":{\"summary\":{\"minimum_deadline\":null},\"entries\":[]},"
                                + "\"identity\":{\"country\":\"US\"},\"defaults\":{\"currency\":\"usd\"}}",
                        MediaType.APPLICATION_JSON));

        StripeConnectedAccount account = client.retrieveAccount("acct_test_double");

        assertThat(account.recipientCapabilityActive()).isTrue();
        assertThat(account.currentlyDue()).isFalse();
        assertThat(account.bankSummaryAvailable()).isFalse();
        assertThat(account.bankAccounts()).isEmpty();
        assertThat(account.toString()).doesNotContain("000123456789");
        server.verify();
    }

    @Test
    void currentlyDueRequirementIsNotClear() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.stripe.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        StripeConnectRestClient client = client(builder, "local-test-secret");
        server.expect(requestTo(containsString("/v2/core/accounts/acct_test_double")))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(
                        "{\"configuration\":{\"recipient\":{\"capabilities\":{\"stripe_balance\":"
                                + "{\"stripe_transfers\":{\"status\":\"restricted\"}}}}},"
                                + "\"requirements\":{\"entries\":[{\"minimum_deadline\":{\"status\":\"currently_due\"}}]}}",
                        MediaType.APPLICATION_JSON));

        StripeConnectedAccount account = client.retrieveAccount("acct_test_double");

        assertThat(account.recipientCapabilityActive()).isFalse();
        assertThat(account.currentlyDue()).isTrue();
        assertThat(account.bankSummaryAvailable()).isFalse();
        server.verify();
    }

    @Test
    void stripeErrorDoesNotExposeResponseBody() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.stripe.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        StripeConnectRestClient client = client(builder, "local-test-secret");
        server.expect(requestTo(containsString("/v2/core/accounts/acct_test_double")))
                .andRespond(withStatus(BAD_REQUEST)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"url\":\"https://connect.stripe.test/setup/hidden-link\"}"));

        assertThatThrownBy(() -> client.retrieveAccount("acct_test_double"))
                .isInstanceOf(StripeConnectException.class)
                .hasMessage("stripe connect request failed")
                .satisfies(exception -> {
                    assertThat(exception.getMessage()).doesNotContain("hidden-link");
                    assertThat(exception.getCause()).isNull();
                });
        server.verify();
    }

    private static StripeConnectRestClient client(RestClient.Builder builder, String secretKey) {
        StripeConnectProperties properties = new StripeConnectProperties();
        properties.setSecretKey(secretKey);
        properties.setReturnUrl(RETURN_URL);
        properties.setRefreshUrl(REFRESH_URL);
        properties.setApiBaseUrl("https://api.stripe.test");
        return new StripeConnectRestClient(properties, builder.build());
    }
}
