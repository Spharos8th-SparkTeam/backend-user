package com.spark.user.payout.stripe;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class StripeConnectRestClient implements StripeConnectClient {

    static final String LINK_ONBOARDING = "account_onboarding";
    static final String LINK_UPDATE = "account_update";

    private final StripeConnectProperties properties;
    private final RestClient restClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public StripeConnectRestClient(StripeConnectProperties properties, RestClient restClient) {
        this.properties = properties;
        this.restClient = restClient;
    }

    @Override
    public String createExpressAccount(UUID memberUuid, String contactEmail, String displayName) {
        requireConfigured();
        if (memberUuid == null || isBlank(contactEmail) || isBlank(displayName)) {
            throw new StripeConnectException();
        }
        ObjectNode body = objectMapper.createObjectNode();
        body.put("contact_email", contactEmail);
        body.put("display_name", displayName);
        body.put("dashboard", "express");
        body.putObject("identity").put("country", properties.getCountry());
        body.putObject("configuration")
                .putObject("recipient")
                .putObject("capabilities")
                .putObject("stripe_balance")
                .putObject("stripe_transfers")
                .put("requested", true);
        ObjectNode defaults = body.putObject("defaults");
        defaults.put("currency", properties.getCurrency());
        defaults.putObject("responsibilities")
                .put("fees_collector", "stripe")
                .put("losses_collector", "stripe");
        JsonNode response = postJson("/v2/core/accounts", body, "payout-acct-" + memberUuid);
        String accountId = textOrNull(response, "id");
        if (accountId == null || !accountId.startsWith("acct_")) {
            throw new StripeConnectException();
        }
        return accountId;
    }

    @Override
    public StripeAccountLink createAccountLink(String stripeAccountId, String linkType) {
        requireConfigured();
        if (isBlank(stripeAccountId) || (!LINK_ONBOARDING.equals(linkType) && !LINK_UPDATE.equals(linkType))) {
            throw new StripeConnectException();
        }
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("account", stripeAccountId);
        form.add("type", linkType);
        form.add("refresh_url", properties.getRefreshUrl());
        form.add("return_url", properties.getReturnUrl());
        return toLink(postForm("/v1/account_links", form));
    }

    @Override
    public StripeConnectedAccount retrieveAccount(String stripeAccountId) {
        requireConfigured();
        if (isBlank(stripeAccountId)) {
            throw new StripeConnectException();
        }
        URI uri = UriComponentsBuilder.fromPath("/v1/accounts/{accountId}")
                .queryParam("expand[]", "external_accounts")
                .build(stripeAccountId);
        JsonNode body = restClient.get()
                .uri(uri)
                .header(HttpHeaders.AUTHORIZATION, authorization())
                .exchange((request, response) -> read(response));
        return toAccount(body);
    }

    private JsonNode postJson(String path, ObjectNode body, String idempotencyKey) {
        try {
            String json = objectMapper.writeValueAsString(body);
            return restClient.post()
                    .uri(path)
                    .header(HttpHeaders.AUTHORIZATION, authorization())
                    .header("Stripe-Version", properties.getApiVersion())
                    .header("Idempotency-Key", idempotencyKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(json)
                    .exchange((request, response) -> read(response));
        } catch (StripeConnectException exception) {
            throw exception;
        } catch (IOException | RuntimeException exception) {
            throw new StripeConnectException();
        }
    }

    private JsonNode postForm(String path, MultiValueMap<String, String> form) {
        return restClient.post()
                .uri(path)
                .header(HttpHeaders.AUTHORIZATION, authorization())
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .exchange((request, response) -> read(response));
    }

    private JsonNode read(RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse response) {
        try {
            if (!response.getStatusCode().is2xxSuccessful()) {
                discard(response.getBody());
                throw new StripeConnectException();
            }
            JsonNode body = objectMapper.readTree(response.getBody());
            if (body == null || body.isNull()) {
                throw new StripeConnectException();
            }
            return body;
        } catch (StripeConnectException exception) {
            throw exception;
        } catch (IOException | RuntimeException exception) {
            throw new StripeConnectException();
        }
    }

    private void requireConfigured() {
        if (isBlank(properties.getSecretKey())
                || isBlank(properties.getReturnUrl())
                || isBlank(properties.getRefreshUrl())
                || isBlank(properties.getApiVersion())
                || isBlank(properties.getCountry())
                || isBlank(properties.getCurrency())) {
            throw new StripeConnectException();
        }
    }

    private String authorization() {
        return "Bearer " + properties.getSecretKey();
    }

    private StripeAccountLink toLink(JsonNode body) {
        JsonNode url = body.get("url");
        JsonNode expiresAt = body.get("expires_at");
        if (url == null || url.asText().isBlank() || expiresAt == null || !expiresAt.canConvertToLong()) {
            throw new StripeConnectException();
        }
        return new StripeAccountLink(url.asText(), Instant.ofEpochSecond(expiresAt.asLong()));
    }

    private static StripeConnectedAccount toAccount(JsonNode body) {
        JsonNode due = body.path("requirements").path("currently_due");
        return new StripeConnectedAccount(
                body.path("details_submitted").asBoolean(false),
                body.path("payouts_enabled").asBoolean(false),
                due.isArray() && !due.isEmpty(),
                bankAccounts(body.path("external_accounts").path("data")));
    }

    // 은행 계좌의 ba_와 표시용 요약만 고른다. 카드와 계좌번호 필드는 읽지 않는다.
    private static List<StripeBankAccount> bankAccounts(JsonNode data) {
        if (!data.isArray()) {
            return List.of();
        }
        List<StripeBankAccount> banks = new ArrayList<>();
        for (JsonNode item : data) {
            if (!"bank_account".equals(item.path("object").asText())) {
                continue;
            }
            String id = textOrNull(item, "id");
            if (id == null || !id.startsWith("ba_")) {
                continue;
            }
            banks.add(new StripeBankAccount(
                    id,
                    textOrNull(item, "account_holder_name"),
                    textOrNull(item, "bank_name"),
                    textOrNull(item, "routing_number"),
                    textOrNull(item, "last4"),
                    textOrNull(item, "status"),
                    item.path("default_for_currency").asBoolean(false)));
        }
        return banks;
    }

    private static String textOrNull(JsonNode node, String field) {
        if (node == null || node.isNull()) {
            return null;
        }
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        String text = value.asText();
        if (text == null || text.isBlank()) {
            return null;
        }
        return text;
    }

    private static void discard(InputStream body) throws IOException {
        if (body != null) {
            body.readAllBytes();
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
