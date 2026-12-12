package com.spark.user.payout.stripe;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class StripeConnectRestClient implements StripeConnectClient {

    static final String LINK_ONBOARDING = "account_onboarding";
    static final String LINK_UPDATE = "account_update";
    private static final int EXTERNAL_ACCOUNT_PAGE_LIMIT = 100;
    private static final int EXTERNAL_ACCOUNT_MAX_PAGES = 50;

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
        // none 이어야 플랫폼이 요구 정보를 받고 account_update 창을 열 수 있다. express 는 대시보드 종류가 고정이다.
        body.put("dashboard", "none");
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
        // recipient 구성은 수수료와 손실 부담을 플랫폼만 허용한다.
        defaults.putObject("responsibilities")
                .put("fees_collector", "application")
                .put("losses_collector", "application");
        // 예전 express 생성 키는 그 계정을 24시간 재사용한다. 대시보드 없는 계정은 다른 키로 만든다.
        JsonNode response = postJson("/v2/core/accounts", body, "payout-acct-none-" + memberUuid);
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

    @Override
    public List<StripeBankAccount> listExternalBankAccounts(String stripeAccountId) {
        requireConfigured();
        if (isBlank(stripeAccountId) || !stripeAccountId.startsWith("acct_")) {
            throw new StripeConnectException();
        }
        List<StripeBankAccount> banks = new ArrayList<>();
        String startingAfter = null;
        boolean sawListedItem = false;
        for (int page = 0; page < EXTERNAL_ACCOUNT_MAX_PAGES; page++) {
            JsonNode body = getJson(externalAccountListUri(stripeAccountId, startingAfter));
            if (!"list".equals(textOrNull(body, "object"))) {
                throw new StripeConnectException();
            }
            JsonNode data = body.get("data");
            if (data == null || !data.isArray()) {
                throw new StripeConnectException();
            }
            String lastId = null;
            for (JsonNode item : data) {
                sawListedItem = true;
                String id = textOrNull(item, "id");
                if (id != null) {
                    lastId = id;
                }
                StripeBankAccount bank = toBankAccount(item);
                if (bank != null) {
                    banks.add(bank);
                }
            }
            if (!hasMore(body)) {
                // 항목은 있는데 ba_가 없으면 빈 목록이 아니다. 빈 목록으로 보면 로컬 행을 전부 지운다.
                if (banks.isEmpty() && sawListedItem) {
                    throw new StripeConnectException();
                }
                return banks;
            }
            if (lastId == null || lastId.equals(startingAfter)) {
                throw new StripeConnectException();
            }
            startingAfter = lastId;
        }
        throw new StripeConnectException();
    }

    @Override
    public StripeBankAccount createExternalBankAccount(String stripeAccountId, String bankAccountToken) {
        requireConfigured();
        if (isBlank(stripeAccountId)
                || !stripeAccountId.startsWith("acct_")
                || isBlank(bankAccountToken)
                || !bankAccountToken.matches("btok_[A-Za-z0-9]+")) {
            throw new StripeConnectException();
        }
        // false를 보내면 Stripe가 같은 통화의 추가 계좌를 거절한다. 필드를 빼면 기존 기본 계좌는 남는다.
        String form = "external_account=" + URLEncoder.encode(bankAccountToken, StandardCharsets.UTF_8);
        JsonNode response = postForm(
                "/v1/accounts/" + stripeAccountId + "/external_accounts",
                form);
        StripeBankAccount bank = toBankAccount(response);
        if (bank == null) {
            throw new StripeConnectException();
        }
        return bank;
    }

    @Override
    public void deleteExternalBankAccount(String stripeAccountId, String externalAccountId) {
        requireConfigured();
        if (isBlank(stripeAccountId)
                || !stripeAccountId.startsWith("acct_")
                || isBlank(externalAccountId)
                || !externalAccountId.startsWith("ba_")) {
            throw new StripeConnectException();
        }
        try {
            restClient.delete()
                    .uri("/v1/accounts/{accountId}/external_accounts/{bankAccountId}",
                            stripeAccountId,
                            externalAccountId)
                    .header(HttpHeaders.AUTHORIZATION, authorization())
                    .header("Stripe-Version", properties.getApiVersion())
                    .exchange((request, response) -> {
                        readDeletion(response);
                        return null;
                    });
        } catch (StripeConnectException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new StripeConnectException();
        }
    }

    // 404는 이미 없는 계좌다. 본문은 읽고 버리며, 예외 메시지에는 넣지 않는다.
    private void readDeletion(RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse response) {
        try {
            if (response.getStatusCode().isSameCodeAs(HttpStatus.NOT_FOUND)) {
                discard(response.getBody());
                return;
            }
            JsonNode body = read(response);
            if (!body.path("deleted").asBoolean(false)) {
                throw new StripeConnectException();
            }
        } catch (StripeConnectException exception) {
            throw exception;
        } catch (IOException | RuntimeException exception) {
            throw new StripeConnectException();
        }
    }

    private URI externalAccountListUri(String stripeAccountId, String startingAfter) {
        UriComponentsBuilder builder = UriComponentsBuilder
                .fromPath("/v1/accounts/{accountId}/external_accounts")
                .queryParam("object", "bank_account")
                .queryParam("limit", EXTERNAL_ACCOUNT_PAGE_LIMIT);
        if (startingAfter != null) {
            builder.queryParam("starting_after", startingAfter);
        }
        return builder.build(stripeAccountId);
    }

    private JsonNode getJson(URI uri) {
        try {
            return restClient.get()
                    .uri(uri)
                    .header(HttpHeaders.AUTHORIZATION, authorization())
                    .header("Stripe-Version", properties.getApiVersion())
                    .exchange((request, response) -> read(response));
        } catch (StripeConnectException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new StripeConnectException();
        }
    }

    private JsonNode postForm(String path, String body) {
        try {
            return restClient.post()
                    .uri(path)
                    .header(HttpHeaders.AUTHORIZATION, authorization())
                    .header("Stripe-Version", properties.getApiVersion())
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(body)
                    .exchange((ignored, response) -> read(response));
        } catch (StripeConnectException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new StripeConnectException();
        }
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

    // v2 계정 조회에는 은행 계좌 id, last4, routing_number가 없다. 요약은 external_accounts 목록에서 만든다.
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

    // 문서의 목록 객체만 읽는다. 계좌번호 전체, fingerprint, metadata는 읽지 않는다.
    private static StripeBankAccount toBankAccount(JsonNode item) {
        if (!"bank_account".equals(textOrNull(item, "object"))) {
            return null;
        }
        String id = textOrNull(item, "id");
        if (id == null || !id.startsWith("ba_")) {
            return null;
        }
        return new StripeBankAccount(
                id,
                textOrNull(item, "account_holder_name"),
                textOrNull(item, "bank_name"),
                bankCode(item),
                textOrNull(item, "last4"),
                textOrNull(item, "status"),
                defaultForCurrency(item));
    }

    private static String bankCode(JsonNode item) {
        String routingNumber = textOrNull(item, "routing_number");
        if (routingNumber == null || routingNumber.length() > 20) {
            return null;
        }
        return routingNumber;
    }

    private static boolean defaultForCurrency(JsonNode item) {
        JsonNode value = item.get("default_for_currency");
        if (value == null || value.isNull() || !value.isBoolean()) {
            return false;
        }
        return value.booleanValue();
    }

    private static boolean hasMore(JsonNode body) {
        JsonNode hasMore = body.get("has_more");
        return hasMore != null && hasMore.isBoolean() && hasMore.booleanValue();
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
