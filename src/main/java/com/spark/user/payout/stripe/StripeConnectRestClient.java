package com.spark.user.payout.stripe;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.time.Instant;
import java.time.format.DateTimeParseException;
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
        // 판매자 연결 계정 국가다. 배송지 country와 플랫폼 계정 국가는 복사하지 않는다.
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
        ObjectNode body = objectMapper.createObjectNode();
        body.put("account", stripeAccountId);
        ObjectNode useCase = body.putObject("use_case");
        useCase.put("type", linkType);
        ObjectNode options = useCase.putObject(linkType);
        options.put("return_url", properties.getReturnUrl());
        options.put("refresh_url", properties.getRefreshUrl());
        return toLink(postJson("/v2/core/account_links", body, null));
    }

    @Override
    public StripeConnectedAccount retrieveAccount(String stripeAccountId) {
        requireConfigured();
        if (isBlank(stripeAccountId)) {
            throw new StripeConnectException();
        }
        URI uri = UriComponentsBuilder.fromPath("/v2/core/accounts/{accountId}")
                .queryParam("include[0]", "configuration.recipient")
                .queryParam("include[1]", "requirements")
                .queryParam("include[2]", "identity")
                .queryParam("include[3]", "defaults")
                .build(stripeAccountId);
        JsonNode body = restClient.get()
                .uri(uri)
                .header(HttpHeaders.AUTHORIZATION, authorization())
                .header("Stripe-Version", properties.getApiVersion())
                .exchange((request, response) -> read(response));
        return toAccount(body);
    }

    private JsonNode postJson(String path, ObjectNode body, String idempotencyKey) {
        try {
            String json = objectMapper.writeValueAsString(body);
            RestClient.RequestBodySpec request = restClient.post()
                    .uri(path)
                    .header(HttpHeaders.AUTHORIZATION, authorization())
                    .header("Stripe-Version", properties.getApiVersion());
            if (idempotencyKey != null) {
                request = request.header("Idempotency-Key", idempotencyKey);
            }
            return request
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(json)
                    .exchange((ignored, response) -> read(response));
        } catch (StripeConnectException exception) {
            throw exception;
        } catch (IOException | RuntimeException exception) {
            throw new StripeConnectException();
        }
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
        String url = textOrNull(body, "url");
        JsonNode expiresAt = body.get("expires_at");
        if (url == null || expiresAt == null || !expiresAt.isTextual()) {
            throw new StripeConnectException();
        }
        try {
            return new StripeAccountLink(url, Instant.parse(expiresAt.asText()));
        } catch (DateTimeParseException exception) {
            throw new StripeConnectException();
        }
    }

    // 2026-11-18.preview 계정 조회의 configuration.recipient에는 ba_, 예금주, 은행명,
    // last4, status, default_for_currency가 없다. 그 문서는 은행 계좌의 다른 v2 경로도
    // 안내하지 않으므로 요약을 만들지 않는다.
    private static StripeConnectedAccount toAccount(JsonNode body) {
        String capability = body.path("configuration")
                .path("recipient")
                .path("capabilities")
                .path("stripe_balance")
                .path("stripe_transfers")
                .path("status")
                .asText("");
        return StripeConnectedAccount.withoutBankSummary(
                "active".equals(capability),
                currentlyDue(body.get("requirements")));
    }

    private static boolean currentlyDue(JsonNode requirements) {
        if (requirements == null || requirements.isNull() || !requirements.isObject()) {
            return true;
        }
        JsonNode summaryStatus = requirements.path("summary").path("minimum_deadline").path("status");
        if ("currently_due".equals(summaryStatus.asText())) {
            return true;
        }
        JsonNode entries = requirements.get("entries");
        if (entries != null && entries.isArray()) {
            for (JsonNode entry : entries) {
                String status = entry.path("minimum_deadline").path("status").asText();
                if ("currently_due".equals(status)) {
                    return true;
                }
            }
        }
        return false;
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
