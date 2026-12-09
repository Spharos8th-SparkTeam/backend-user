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
import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class StripeConnectRestClientTest {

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
                .andExpect(content().string(containsString("\"country\":\"kr\"")))
                .andExpect(content().string(containsString("\"currency\":\"krw\"")))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("account_number"))))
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
        server.expect(requestTo("https://api.stripe.test/v1/account_links"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().string(containsString("type=account_onboarding")))
                .andExpect(content().string(containsString("account=acct_test_double")))
                .andExpect(content().string(containsString("refresh_url=")))
                .andExpect(content().string(containsString("return_url=")))
                .andRespond(withSuccess(
                        "{\"url\":\"https://connect.stripe.test/setup/example\",\"expires_at\":1893456000}",
                        MediaType.APPLICATION_JSON));

        StripeAccountLink link = client.createAccountLink("acct_test_double", "account_onboarding");

        assertThat(link.url()).isEqualTo("https://connect.stripe.test/setup/example");
        assertThat(link.expiresAt()).isEqualTo(Instant.ofEpochSecond(1893456000L));
        server.verify();
    }

    @Test
    void createsUpdateLinkOnlyForTheUpdateType() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.stripe.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        StripeConnectRestClient client = client(builder, "local-test-secret");
        server.expect(requestTo("https://api.stripe.test/v1/account_links"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().string(containsString("type=account_update")))
                .andRespond(withSuccess(
                        "{\"url\":\"https://connect.stripe.test/setup/update\",\"expires_at\":1893456000}",
                        MediaType.APPLICATION_JSON));

        StripeAccountLink link = client.createAccountLink("acct_test_double", "account_update");

        assertThat(link.url()).isEqualTo("https://connect.stripe.test/setup/update");
        assertThatThrownBy(() -> client.createAccountLink("acct_test_double", "account_onboarding_again"))
                .isInstanceOf(StripeConnectException.class);
        server.verify();
    }

    @Test
    void readsIncompleteAccountAndHidesErrorBody() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.stripe.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        StripeConnectRestClient client = client(builder, "local-test-secret");
        server.expect(requestTo(containsString("/v1/accounts/acct_test_double")))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(
                        "{\"details_submitted\":false,\"payouts_enabled\":false,"
                                + "\"requirements\":{\"currently_due\":[\"external_account\"]}}",
                        MediaType.APPLICATION_JSON));

        StripeConnectedAccount account = client.retrieveAccount("acct_test_double");

        assertThat(account.detailsSubmitted()).isFalse();
        assertThat(account.payoutsEnabled()).isFalse();
        assertThat(account.currentlyDue()).isTrue();
        assertThat(account.bankAccounts()).isEmpty();
        server.verify();
    }

    @Test
    void readsBankSummariesAndDropsFullAccountNumber() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.stripe.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        StripeConnectRestClient client = client(builder, "local-test-secret");
        server.expect(requestTo(containsString("/v1/accounts/acct_test_double")))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(
                        "{\"details_submitted\":true,\"payouts_enabled\":true,"
                                + "\"requirements\":{\"currently_due\":[]},"
                                + "\"external_accounts\":{\"data\":["
                                + "{\"id\":\"ba_hidden_first\",\"object\":\"bank_account\","
                                + "\"account_holder_name\":\"첫번째\",\"bank_name\":\"첫번째은행\","
                                + "\"last4\":\"1111\",\"routing_number\":\"004\",\"status\":\"new\","
                                + "\"default_for_currency\":false},"
                                + "{\"id\":\"card_hidden\",\"object\":\"card\",\"last4\":\"4242\"},"
                                + "{\"id\":\"ba_hidden_default\",\"object\":\"bank_account\","
                                + "\"account_holder_name\":\"홍길동\",\"bank_name\":\"예시은행\","
                                + "\"account_number\":\"000123456789\",\"last4\":\"6789\","
                                + "\"routing_number\":\"088\",\"status\":\"verified\","
                                + "\"default_for_currency\":true}"
                                + "]}}",
                        MediaType.APPLICATION_JSON));

        StripeConnectedAccount account = client.retrieveAccount("acct_test_double");

        assertThat(account.detailsSubmitted()).isTrue();
        assertThat(account.payoutsEnabled()).isTrue();
        assertThat(account.currentlyDue()).isFalse();
        assertThat(account.bankAccounts()).extracting(StripeBankAccount::id)
                .containsExactly("ba_hidden_first", "ba_hidden_default");
        assertThat(account.bankAccounts().get(1).holderName()).isEqualTo("홍길동");
        assertThat(account.bankAccounts().get(1).bankName()).isEqualTo("예시은행");
        assertThat(account.bankAccounts().get(1).last4()).isEqualTo("6789");
        assertThat(account.bankAccounts().get(1).bankCode()).isEqualTo("088");
        assertThat(account.toString()).doesNotContain("000123456789");
        server.verify();
    }

    @Test
    void blankBankFieldsStayNull() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.stripe.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        StripeConnectRestClient client = client(builder, "local-test-secret");
        server.expect(requestTo(containsString("/v1/accounts/acct_test_double")))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(
                        "{\"details_submitted\":false,\"payouts_enabled\":false,"
                                + "\"requirements\":{\"currently_due\":[\"external_account\"]},"
                                + "\"external_accounts\":{\"data\":[{\"id\":\"ba_blank\",\"object\":\"bank_account\","
                                + "\"account_holder_name\":\"\",\"bank_name\":null}]}}",
                        MediaType.APPLICATION_JSON));

        StripeConnectedAccount account = client.retrieveAccount("acct_test_double");

        assertThat(account.currentlyDue()).isTrue();
        assertThat(account.bankAccounts()).hasSize(1);
        assertThat(account.bankAccounts().get(0).holderName()).isNull();
        assertThat(account.bankAccounts().get(0).bankName()).isNull();
        assertThat(account.bankAccounts().get(0).last4()).isNull();
        server.verify();
    }

    @Test
    void stripeErrorDoesNotExposeResponseBody() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.stripe.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        StripeConnectRestClient client = client(builder, "local-test-secret");
        server.expect(requestTo(containsString("/v1/accounts/acct_test_double")))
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
        properties.setReturnUrl("http://127.0.0.1:3000/mypage/accounts");
        properties.setRefreshUrl("http://127.0.0.1:3000/mypage/accounts?stripe=refresh");
        properties.setApiBaseUrl("https://api.stripe.test");
        return new StripeConnectRestClient(properties, builder.build());
    }
}
