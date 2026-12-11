package com.spark.user.payout.stripe;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.NOT_FOUND;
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
                .andExpect(header("Idempotency-Key", "payout-acct-none-" + memberUuid))
                .andExpect(content().string(containsString("\"dashboard\":\"none\"")))
                .andExpect(content().string(containsString("\"country\":\"us\"")))
                .andExpect(content().string(containsString("\"currency\":\"usd\"")))
                .andExpect(content().string(containsString("\"fees_collector\":\"application\"")))
                .andExpect(content().string(containsString("\"losses_collector\":\"application\"")))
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

    @Test
    void listsExternalBankAccountsFromTheDocumentedEndpoint() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.stripe.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        StripeConnectRestClient client = client(builder, "local-test-secret");
        server.expect(requestTo(containsString("/v1/accounts/acct_test_double/external_accounts")))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Stripe-Version", "2026-11-18.preview"))
                .andExpect(requestTo(containsString("object=bank_account")))
                .andExpect(requestTo(containsString("limit=100")))
                .andExpect(requestTo(not(containsString("starting_after"))))
                .andRespond(withSuccess(
                        "{\"object\":\"list\",\"has_more\":true,\"data\":["
                                + "{\"id\":\"ba_1NB1IV\",\"object\":\"bank_account\","
                                + "\"account_holder_name\":\"Jane Austen\","
                                + "\"bank_name\":\"STRIPE TEST BANK\","
                                + "\"routing_number\":\"110000000\",\"last4\":\"6789\","
                                + "\"status\":\"new\",\"default_for_currency\":true,"
                                + "\"fingerprint\":\"1JWtPxqbdX5Gamtc\","
                                + "\"metadata\":{\"secret\":\"do-not-store\"},"
                                + "\"account_number\":\"000123456789\"},"
                                + "{\"id\":\"card_skip\",\"object\":\"card\",\"last4\":\"4242\"}]}",
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("starting_after=card_skip")))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Stripe-Version", "2026-11-18.preview"))
                .andExpect(requestTo(containsString("object=bank_account")))
                .andRespond(withSuccess(
                        "{\"object\":\"list\",\"has_more\":false,\"data\":["
                                + "{\"id\":\"ba_long_routing\",\"object\":\"bank_account\","
                                + "\"routing_number\":\"123456789012345678901\","
                                + "\"last4\":\"1111\",\"status\":\"errored\","
                                + "\"default_for_currency\":null},"
                                + "{\"id\":\"not_ba\",\"object\":\"bank_account\",\"status\":\"new\"}]}",
                        MediaType.APPLICATION_JSON));

        List<StripeBankAccount> banks = client.listExternalBankAccounts("acct_test_double");

        assertThat(banks).hasSize(2);
        assertThat(banks.get(0).id()).isEqualTo("ba_1NB1IV");
        assertThat(banks.get(0).holderName()).isEqualTo("Jane Austen");
        assertThat(banks.get(0).bankName()).isEqualTo("STRIPE TEST BANK");
        assertThat(banks.get(0).bankCode()).isEqualTo("110000000");
        assertThat(banks.get(0).last4()).isEqualTo("6789");
        assertThat(banks.get(0).status()).isEqualTo("new");
        assertThat(banks.get(0).defaultForCurrency()).isTrue();
        assertThat(banks.get(1).id()).isEqualTo("ba_long_routing");
        assertThat(banks.get(1).bankCode()).isNull();
        assertThat(banks.get(1).defaultForCurrency()).isFalse();
        assertThat(banks.get(1).status()).isEqualTo("errored");
        assertThat(banks.toString()).doesNotContain("1JWtPxqbdX5Gamtc", "do-not-store", "000123456789", "not_ba");
        server.verify();
    }

    @Test
    void externalAccountListFailureDoesNotExposeBody() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.stripe.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        StripeConnectRestClient client = client(builder, "local-test-secret");
        server.expect(requestTo(containsString("/v1/accounts/acct_test_double/external_accounts")))
                .andRespond(withStatus(BAD_REQUEST)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"account_number\":\"000123456789\"}"));

        assertThatThrownBy(() -> client.listExternalBankAccounts("acct_test_double"))
                .isInstanceOf(StripeConnectException.class)
                .hasMessage("stripe connect request failed")
                .satisfies(exception -> assertThat(exception.getMessage()).doesNotContain("000123456789"));
        server.verify();
    }

    @Test
    void externalAccountListWithoutBankIdsFailsWithoutExposingBody() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.stripe.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        StripeConnectRestClient client = client(builder, "local-test-secret");
        server.expect(requestTo(containsString("/v1/accounts/acct_test_double/external_accounts")))
                .andRespond(withSuccess(
                        "{\"object\":\"list\",\"has_more\":false,\"data\":["
                                + "{\"id\":\"card_1\",\"object\":\"card\",\"account_number\":\"000123456789\"}]}",
                        MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.listExternalBankAccounts("acct_test_double"))
                .isInstanceOf(StripeConnectException.class)
                .hasMessage("stripe connect request failed")
                .satisfies(exception -> assertThat(exception.getMessage()).doesNotContain("000123456789"));
        server.verify();
    }

    @Test
    void deletesExternalBankAccountOnlyWhenStripeMarksDeleted() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.stripe.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        StripeConnectRestClient client = client(builder, "local-test-secret");
        server.expect(requestTo(
                        "https://api.stripe.test/v1/accounts/acct_test_double/external_accounts/ba_1NAz2w"))
                .andExpect(method(HttpMethod.DELETE))
                .andExpect(header("Stripe-Version", "2026-11-18.preview"))
                .andRespond(withSuccess(
                        "{\"id\":\"ba_1NAz2w\",\"object\":\"bank_account\",\"deleted\":true}",
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("/external_accounts/ba_rejected")))
                .andRespond(withStatus(BAD_REQUEST)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"account_number\":\"000999\"}"));

        client.deleteExternalBankAccount("acct_test_double", "ba_1NAz2w");
        assertThatThrownBy(() -> client.deleteExternalBankAccount("acct_test_double", "ba_rejected"))
                .isInstanceOf(StripeConnectException.class)
                .hasMessage("stripe connect request failed");
        server.verify();
    }

    @Test
    void missingExternalBankAccountDeleteReturnsWithoutExposingBody() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.stripe.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        StripeConnectRestClient client = client(builder, "local-test-secret");
        server.expect(requestTo(
                        "https://api.stripe.test/v1/accounts/acct_test_double/external_accounts/ba_missing"))
                .andExpect(method(HttpMethod.DELETE))
                .andExpect(header("Stripe-Version", "2026-11-18.preview"))
                .andRespond(withStatus(NOT_FOUND)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"account_number\":\"000123456789\",\"deleted\":false}"));

        Throwable thrown = catchThrowable(
                () -> client.deleteExternalBankAccount("acct_test_double", "ba_missing"));

        assertThat(String.valueOf(thrown)).doesNotContain("000123456789");
        assertThat(thrown).isNull();
        server.verify();
    }

    @Test
    void createsExternalBankAccountFromTokenWithoutAccountNumber() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.stripe.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        StripeConnectRestClient client = client(builder, "local-test-secret");
        server.expect(requestTo(
                        "https://api.stripe.test/v1/accounts/acct_test_double/external_accounts"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Stripe-Version", "2026-11-18.preview"))
                .andExpect(content().contentType("application/x-www-form-urlencoded"))
                .andExpect(content().string("external_account=btok_testtoken"))
                .andExpect(content().string(not(containsString("default_for_currency"))))
                .andExpect(content().string(not(containsString("account_number"))))
                .andRespond(withSuccess(
                        "{\"id\":\"ba_added\",\"object\":\"bank_account\","
                                + "\"account_holder_name\":\"Jane Austen\","
                                + "\"bank_name\":\"STRIPE TEST BANK\","
                                + "\"routing_number\":\"110000000\",\"last4\":\"9991\","
                                + "\"status\":\"verified\",\"default_for_currency\":false,"
                                + "\"account_number\":\"000999999991\"}",
                        MediaType.APPLICATION_JSON));

        StripeBankAccount bank = client.createExternalBankAccount("acct_test_double", "btok_testtoken");

        assertThat(bank.id()).isEqualTo("ba_added");
        assertThat(bank.last4()).isEqualTo("9991");
        assertThat(bank.status()).isEqualTo("verified");
        assertThat(bank.defaultForCurrency()).isFalse();
        assertThat(bank.toString()).doesNotContain("000999999991");
        server.verify();
    }

    @Test
    void rejectsRawAccountNumberBeforeCallingStripe() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.stripe.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        StripeConnectRestClient client = client(builder, "local-test-secret");

        assertThatThrownBy(() -> client.createExternalBankAccount("acct_test_double", "000123456789"))
                .isInstanceOf(StripeConnectException.class)
                .hasMessage("stripe connect request failed");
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
