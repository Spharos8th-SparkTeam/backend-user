package com.spark.user.payout.stripe;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;

public class StripeConnectRestClient implements StripeConnectClient {

    private final StripeConnectProperties properties;
    private final RestClient restClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public StripeConnectRestClient(StripeConnectProperties properties, RestClient restClient) {
        this.properties = properties;
        this.restClient = restClient;
    }

    @Override
    public StripeAccountLink createOnboardingLink(String stripeAccountId) {
        requireReady(stripeAccountId);
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("account", stripeAccountId);
        form.add("type", "account_onboarding");
        form.add("refresh_url", properties.getRefreshUrl());
        form.add("return_url", properties.getReturnUrl());
        JsonNode body = post("/v1/account_links", form);
        return toLink(body);
    }

    @Override
    public StripeConnectedAccount retrieveAccount(String stripeAccountId) {
        requireReady(stripeAccountId);
        JsonNode body = restClient.get()
                .uri("/v1/accounts/{accountId}", stripeAccountId)
                .header(HttpHeaders.AUTHORIZATION, authorization())
                .exchange((request, response) -> read(response));
        return toAccount(body);
    }

    private JsonNode post(String path, MultiValueMap<String, String> form) {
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

    private void requireReady(String stripeAccountId) {
        if (isBlank(properties.getSecretKey())
                || isBlank(properties.getReturnUrl())
                || isBlank(properties.getRefreshUrl())
                || isBlank(stripeAccountId)) {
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
        JsonNode bankAccount = payoutBankAccount(body.path("external_accounts").path("data"));
        return new StripeConnectedAccount(
                body.path("details_submitted").asBoolean(false),
                body.path("payouts_enabled").asBoolean(false),
                due.isArray() && !due.isEmpty(),
                textOrNull(bankAccount, "account_holder_name"),
                textOrNull(bankAccount, "bank_name"),
                textOrNull(bankAccount, "last4"));
    }

    // 같은 GET 본문의 은행 계좌만 본다. 카드와 ba_ 식별자는 고르지 않는다.
    private static JsonNode payoutBankAccount(JsonNode data) {
        if (!data.isArray()) {
            return null;
        }
        JsonNode first = null;
        for (JsonNode item : data) {
            if (!"bank_account".equals(item.path("object").asText())) {
                continue;
            }
            if (item.path("default_for_currency").asBoolean(false)) {
                return item;
            }
            if (first == null) {
                first = item;
            }
        }
        return first;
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
