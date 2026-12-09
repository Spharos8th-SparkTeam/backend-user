package com.spark.user.payout.stripe;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.http.HttpStatus.BAD_REQUEST;

class StripeConnectRestClientTest {

    @Test
    void emptySecretDoesNotCallStripe() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.stripe.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        StripeConnectRestClient client = client(builder, "");

        assertThatThrownBy(() -> client.createOnboardingLink("acct_test_double"))
                .isInstanceOf(StripeConnectException.class)
                .hasMessage("stripe connect request failed");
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

        StripeAccountLink link = client.createOnboardingLink("acct_test_double");

        assertThat(link.url()).isEqualTo("https://connect.stripe.test/setup/example");
        assertThat(link.expiresAt()).isEqualTo(Instant.ofEpochSecond(1893456000L));
        server.verify();
    }

    @Test
    void readsIncompleteAccountAndHidesErrorBody() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.stripe.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        StripeConnectRestClient client = client(builder, "local-test-secret");
        server.expect(requestTo("https://api.stripe.test/v1/accounts/acct_test_double"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(
                        "{\"details_submitted\":false,\"payouts_enabled\":false,"
                                + "\"requirements\":{\"currently_due\":[\"external_account\"]}}",
                        MediaType.APPLICATION_JSON));

        StripeConnectedAccount account = client.retrieveAccount("acct_test_double");

        assertThat(account.detailsSubmitted()).isFalse();
        assertThat(account.payoutsEnabled()).isFalse();
        assertThat(account.currentlyDue()).isTrue();
        assertThat(account.holderName()).isNull();
        assertThat(account.bankName()).isNull();
        assertThat(account.last4()).isNull();
        server.verify();
    }

    @Test
    void readsBankDisplayFieldsFromTheAccountGet() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.stripe.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        StripeConnectRestClient client = client(builder, "local-test-secret");
        server.expect(requestTo("https://api.stripe.test/v1/accounts/acct_test_double"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(
                        "{\"details_submitted\":true,\"payouts_enabled\":true,"
                                + "\"requirements\":{\"currently_due\":[]},"
                                + "\"external_accounts\":{\"data\":["
                                + "{\"id\":\"ba_hidden_first\",\"object\":\"bank_account\","
                                + "\"account_holder_name\":\"첫번째\",\"bank_name\":\"첫번째은행\","
                                + "\"last4\":\"1111\",\"default_for_currency\":false},"
                                + "{\"id\":\"card_hidden\",\"object\":\"card\",\"last4\":\"4242\"},"
                                + "{\"id\":\"ba_hidden_default\",\"object\":\"bank_account\","
                                + "\"account_holder_name\":\"홍길동\",\"bank_name\":\"예시은행\","
                                + "\"last4\":\"6789\",\"default_for_currency\":true,"
                                + "\"country\":\"KR\",\"currency\":\"krw\"}"
                                + "]}}",
                        MediaType.APPLICATION_JSON));

        StripeConnectedAccount account = client.retrieveAccount("acct_test_double");

        assertThat(account.detailsSubmitted()).isTrue();
        assertThat(account.payoutsEnabled()).isTrue();
        assertThat(account.currentlyDue()).isFalse();
        assertThat(account.holderName()).isEqualTo("홍길동");
        assertThat(account.bankName()).isEqualTo("예시은행");
        assertThat(account.last4()).isEqualTo("6789");
        server.verify();
    }

    @Test
    void blankBankFieldsStayNull() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.stripe.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        StripeConnectRestClient client = client(builder, "local-test-secret");
        server.expect(requestTo("https://api.stripe.test/v1/accounts/acct_test_double"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(
                        "{\"details_submitted\":false,\"payouts_enabled\":false,"
                                + "\"requirements\":{\"currently_due\":[\"external_account\"]},"
                                + "\"external_accounts\":{\"data\":[{\"object\":\"bank_account\","
                                + "\"account_holder_name\":\"\",\"bank_name\":null}]}}",
                        MediaType.APPLICATION_JSON));

        StripeConnectedAccount account = client.retrieveAccount("acct_test_double");

        assertThat(account.currentlyDue()).isTrue();
        assertThat(account.holderName()).isNull();
        assertThat(account.bankName()).isNull();
        assertThat(account.last4()).isNull();
        server.verify();
    }

    @Test
    void stripeErrorDoesNotExposeResponseBody() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.stripe.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        StripeConnectRestClient client = client(builder, "local-test-secret");
        server.expect(requestTo("https://api.stripe.test/v1/accounts/acct_test_double"))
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
