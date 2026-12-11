package com.spark.user.payout;

import com.spark.user.auth.LoginJwtTestSupport;
import com.spark.user.member.entity.Member;
import com.spark.user.member.repository.MemberRepository;
import com.spark.user.payout.entity.MemberPayoutAccount;
import com.spark.user.payout.entity.MemberStripeAccount;
import com.spark.user.payout.repository.MemberPayoutAccountRepository;
import com.spark.user.payout.repository.MemberStripeAccountRepository;
import com.spark.user.payout.stripe.StripeAccountLink;
import com.spark.user.payout.stripe.StripeBankAccount;
import com.spark.user.payout.stripe.StripeConnectClient;
import com.spark.user.payout.stripe.StripeConnectException;
import com.spark.user.payout.stripe.StripeConnectedAccount;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("standalone")
@Import(PayoutStandaloneTransactions.class)
class PayoutOnboardingAccessTest {

    private static final String MAPPED_ACCOUNT_ID = "acct_test_double";
    private static final String CREATED_ACCOUNT_ID = "acct_created_double";
    private static final String CLIENT_ACCOUNT_ID = "acct_from_client";
    private static final String LINK_URL = "https://connect.stripe.test/setup/example";
    private static final Instant EXPIRES_AT = Instant.parse("2030-01-01T00:05:00Z");
    private static final String ONBOARD = "{\"purpose\":\"ONBOARD\"}";
    private static final String UPDATE = "{\"purpose\":\"UPDATE\"}";

    @DynamicPropertySource
    static void jwtProperties(DynamicPropertyRegistry registry) {
        LoginJwtTestSupport.registerConnected(registry);
    }

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private MemberRepository memberRepository;

    @MockitoBean
    private MemberStripeAccountRepository mappingRepository;

    @MockitoBean
    private MemberPayoutAccountRepository payoutAccountRepository;

    @MockitoBean
    private StripeConnectClient stripeConnectClient;

    private final List<MemberPayoutAccount> storedAccounts = new ArrayList<>();

    private Member member;

    @BeforeEach
    void stubMemberWithoutMapping() {
        storedAccounts.clear();
        member = Member.createForSignup("payout-owner@example.com", "payoutOwner", "ko");
        lenient().when(memberRepository.findByMemberUuid(member.getMemberUuid())).thenReturn(Optional.of(member));
        lenient().when(memberRepository.findByMemberUuidForUpdate(member.getMemberUuid()))
                .thenReturn(Optional.of(member));
        lenient().when(mappingRepository.findByMemberUuid(any())).thenReturn(Optional.empty());
        lenient().when(mappingRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        lenient().when(payoutAccountRepository.saveAndFlush(any())).thenAnswer(invocation -> {
            remember(invocation.getArgument(0));
            return invocation.getArgument(0);
        });
        lenient().when(payoutAccountRepository.findByExternalAccountId(any())).thenAnswer(invocation -> {
            String externalAccountId = invocation.getArgument(0);
            return storedAccounts.stream()
                    .filter(row -> externalAccountId.equals(row.getExternalAccountId()))
                    .findFirst();
        });
        lenient().when(payoutAccountRepository.findByAccountUuid(any())).thenAnswer(invocation -> {
            UUID accountId = invocation.getArgument(0);
            return storedAccounts.stream()
                    .filter(row -> accountId.equals(row.getAccountUuid()))
                    .findFirst();
        });
        lenient().when(payoutAccountRepository.findByMemberUuid(any())).thenAnswer(invocation -> {
            UUID memberUuid = invocation.getArgument(0);
            return storedAccounts.stream()
                    .filter(row -> memberUuid.equals(row.getMemberUuid()))
                    .toList();
        });
    }

    @Test
    void anonymousCallsAreUnauthorized() throws Exception {
        String userId = member.getMemberUuid().toString();
        UUID accountId = UUID.randomUUID();

        mockMvc.perform(get("/api/v1/users/" + userId + "/payout-account/status"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4103));
        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-account/onboarding-link")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ONBOARD))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-account/sync"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/users/" + userId + "/payout-accounts"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bankAccountToken\":\"btok_added\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4103));
        mockMvc.perform(get("/api/v1/users/" + userId + "/payout-accounts/" + accountId))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(put("/api/v1/users/" + userId + "/payout-accounts/" + accountId + "/default"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/v1/users/" + userId + "/payout-accounts/" + accountId))
                .andExpect(status().isUnauthorized());
        verify(stripeConnectClient, never()).createExpressAccount(any(), any(), any());
        verify(stripeConnectClient, never()).createAccountLink(any(), any());
        verify(stripeConnectClient, never()).retrieveAccount(any());
        verify(stripeConnectClient, never()).createExternalBankAccount(any(), any());
    }

    @Test
    void otherMemberIsForbidden() throws Exception {
        String otherUserId = UUID.randomUUID().toString();
        String authorization = LoginJwtTestSupport.bearer(member.getMemberUuid());
        UUID accountId = UUID.randomUUID();

        mockMvc.perform(get("/api/v1/users/" + otherUserId + "/payout-account/status")
                        .header("Authorization", authorization))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(4300));
        mockMvc.perform(post("/api/v1/users/" + otherUserId + "/payout-account/onboarding-link")
                        .header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ONBOARD))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(4300));
        mockMvc.perform(post("/api/v1/users/" + otherUserId + "/payout-account/sync")
                        .header("Authorization", authorization))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/users/" + otherUserId + "/payout-accounts")
                        .header("Authorization", authorization))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/users/" + otherUserId + "/payout-accounts")
                        .header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bankAccountToken\":\"btok_added\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(4300));
        mockMvc.perform(get("/api/v1/users/" + otherUserId + "/payout-accounts/" + accountId)
                        .header("Authorization", authorization))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/v1/users/" + otherUserId + "/payout-accounts/" + accountId + "/default")
                        .header("Authorization", authorization))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/v1/users/" + otherUserId + "/payout-accounts/" + accountId)
                        .header("Authorization", authorization))
                .andExpect(status().isForbidden());
        verify(stripeConnectClient, never()).createAccountLink(any(), any());
        verify(stripeConnectClient, never()).retrieveAccount(any());
        verify(stripeConnectClient, never()).createExternalBankAccount(any(), any());
    }

    @Test
    void legacyAccountPathsDoNotInsertSummary() throws Exception {
        String userId = member.getMemberUuid().toString();
        String authorization = LoginJwtTestSupport.bearer(member.getMemberUuid());
        String body = """
                {
                  "holderName": "김예금",
                  "bankName": "예시은행",
                  "bankCode": "000",
                  "accountNumber": "110123456789",
                  "defaultAccount": true
                }
                """;

        mockMvc.perform(post("/api/v1/users/" + userId + "/account")
                        .header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.status").value(410))
                .andExpect(jsonPath("$.code").value(4018))
                .andExpect(jsonPath("$.accountId").doesNotExist())
                .andExpect(content().string(not(containsString("110123456789"))));
        mockMvc.perform(get("/api/v1/users/" + userId + "/account")
                        .header("Authorization", authorization))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value(4018))
                .andExpect(jsonPath("$").isMap())
                .andExpect(jsonPath("$.accountId").doesNotExist());

        assertThat(storedAccounts).isEmpty();
        verify(payoutAccountRepository, never()).save(any());
        verify(payoutAccountRepository, never()).saveAndFlush(any());
        verify(mappingRepository, never()).saveAndFlush(any());
        verify(stripeConnectClient, never()).createExpressAccount(any(), any(), any());
        verify(stripeConnectClient, never()).createAccountLink(any(), any());
        verify(stripeConnectClient, never()).retrieveAccount(any());
    }

    @Test
    void missingMemberIsNotFound() throws Exception {
        String userId = member.getMemberUuid().toString();
        when(memberRepository.findByMemberUuid(member.getMemberUuid())).thenReturn(Optional.empty());
        when(memberRepository.findByMemberUuidForUpdate(member.getMemberUuid())).thenReturn(Optional.empty());
        String authorization = LoginJwtTestSupport.bearer(member.getMemberUuid());

        mockMvc.perform(get("/api/v1/users/" + userId + "/payout-account/status")
                        .header("Authorization", authorization))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(4200));
        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-account/onboarding-link")
                        .header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ONBOARD))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(4200));
        verify(stripeConnectClient, never()).createExpressAccount(any(), any(), any());
        verify(mappingRepository, never()).saveAndFlush(any());
    }

    @Test
    void missingMappingCreatesAccountAndOnboardingLink() throws Exception {
        when(stripeConnectClient.createExpressAccount(
                member.getMemberUuid(),
                member.getEmail(),
                member.getNickname())).thenReturn(CREATED_ACCOUNT_ID);
        when(stripeConnectClient.createAccountLink(CREATED_ACCOUNT_ID, "account_onboarding"))
                .thenReturn(new StripeAccountLink(LINK_URL, EXPIRES_AT));
        String userId = member.getMemberUuid().toString();
        String authorization = LoginJwtTestSupport.bearer(member.getMemberUuid());

        mockMvc.perform(get("/api/v1/users/" + userId + "/payout-account/status")
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.registrationStatus").value("UNREGISTERED"))
                .andExpect(content().string(not(containsString("acct_"))));
        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-account/onboarding-link")
                        .header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ONBOARD))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.url").value(LINK_URL))
                .andExpect(jsonPath("$.expiresAt").value("2030-01-01T00:05:00Z"))
                .andExpect(jsonPath("$.purpose").value("ONBOARD"))
                .andExpect(jsonPath("$.linkType").value("account_onboarding"))
                .andExpect(content().string(not(containsString(CREATED_ACCOUNT_ID))));
        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-account/onboarding-link")
                        .header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"purpose\":\"account_onboarding\",\"stripeAccountId\":\""
                                + CLIENT_ACCOUNT_ID + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4000));

        verify(stripeConnectClient).createExpressAccount(
                member.getMemberUuid(),
                member.getEmail(),
                member.getNickname());
        verify(stripeConnectClient).createAccountLink(CREATED_ACCOUNT_ID, "account_onboarding");
        verify(stripeConnectClient, never()).createAccountLink(eq(CLIENT_ACCOUNT_ID), any());
        verify(mappingRepository).saveAndFlush(any(MemberStripeAccount.class));
        verify(payoutAccountRepository, never()).saveAndFlush(any());
        assertThat(storedAccounts).isEmpty();
    }

    @Test
    void incompleteSyncDoesNotStoreVerified() throws Exception {
        stubMapping();
        when(stripeConnectClient.retrieveAccount(MAPPED_ACCOUNT_ID)).thenReturn(accountState(false, true));
        when(stripeConnectClient.listExternalBankAccounts(MAPPED_ACCOUNT_ID))
                .thenReturn(List.of(bank("ba_pending", "new", false)));
        when(stripeConnectClient.createAccountLink(MAPPED_ACCOUNT_ID, "account_onboarding"))
                .thenReturn(new StripeAccountLink(LINK_URL, EXPIRES_AT));
        String userId = member.getMemberUuid().toString();
        String authorization = LoginJwtTestSupport.bearer(member.getMemberUuid());

        mockMvc.perform(get("/api/v1/users/" + userId + "/payout-account/status")
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.registrationStatus").value("INCOMPLETE"))
                .andExpect(jsonPath("$.stripeAccountId").doesNotExist());
        mockMvc.perform(get("/api/v1/users/" + userId + "/payout-accounts")
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
        assertThat(storedAccounts).isEmpty();

        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-account/onboarding-link")
                        .header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"purpose\":\"ONBOARD\",\"stripeAccountId\":\"" + CLIENT_ACCOUNT_ID + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.linkType").value("account_onboarding"))
                .andExpect(content().string(not(containsString(MAPPED_ACCOUNT_ID))))
                .andExpect(content().string(not(containsString(CLIENT_ACCOUNT_ID))));

        String firstAccountId = syncAndReadAccountId(userId, authorization, "PENDING");
        String secondAccountId = syncAndReadAccountId(userId, authorization, "PENDING");

        assertThat(secondAccountId).isEqualTo(firstAccountId);
        assertThat(storedAccounts).hasSize(1);
        assertThat(storedAccounts).noneMatch(row -> "VERIFIED".equals(row.getVerificationStatus()));
        assertThat(storedAccounts.get(0).isDefaultAccount()).isFalse();
        verify(stripeConnectClient, never()).createExpressAccount(any(), any(), any());
        verify(stripeConnectClient).createAccountLink(MAPPED_ACCOUNT_ID, "account_onboarding");
        verify(stripeConnectClient, never()).createAccountLink(eq(CLIENT_ACCOUNT_ID), any());
    }

    @Test
    void completedSyncIsIdempotentAndRejectsAnotherOnboardingLink() throws Exception {
        stubMapping();
        when(stripeConnectClient.retrieveAccount(MAPPED_ACCOUNT_ID)).thenReturn(accountState(true, false));
        when(stripeConnectClient.listExternalBankAccounts(MAPPED_ACCOUNT_ID))
                .thenReturn(List.of(bank("ba_verified", "new", true)));
        when(stripeConnectClient.createAccountLink(MAPPED_ACCOUNT_ID, "account_update"))
                .thenReturn(new StripeAccountLink(LINK_URL, EXPIRES_AT));
        String userId = member.getMemberUuid().toString();
        String authorization = LoginJwtTestSupport.bearer(member.getMemberUuid());

        mockMvc.perform(get("/api/v1/users/" + userId + "/payout-account/status")
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.registrationStatus").value("COMPLETE"));
        assertThat(storedAccounts).isEmpty();

        String firstAccountId = syncAndReadAccountId(userId, authorization, "VERIFIED");
        String secondAccountId = syncAndReadAccountId(userId, authorization, "VERIFIED");
        assertThat(secondAccountId).isEqualTo(firstAccountId);
        assertThat(storedAccounts).hasSize(1);
        assertThat(storedAccounts).filteredOn(MemberPayoutAccount::isDefaultAccount).hasSize(1);

        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-account/onboarding-link")
                        .header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ONBOARD))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(4019));
        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-account/onboarding-link")
                        .header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(UPDATE))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.purpose").value("UPDATE"))
                .andExpect(jsonPath("$.linkType").value("account_update"))
                .andExpect(content().string(not(containsString(MAPPED_ACCOUNT_ID))));

        String thirdAccountId = syncAndReadAccountId(userId, authorization, "VERIFIED");
        assertThat(thirdAccountId).isEqualTo(firstAccountId);
        assertThat(storedAccounts).hasSize(1);

        when(stripeConnectClient.listExternalBankAccounts(MAPPED_ACCOUNT_ID)).thenReturn(List.of(
                bank("ba_verified", "new", true),
                bank("ba_second", "tokenized_account_number_deactivated", false)));
        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-account/sync")
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].defaultAccount").value(true))
                .andExpect(jsonPath("$[1].defaultAccount").value(false))
                .andExpect(jsonPath("$[0].accountNumber").doesNotExist())
                .andExpect(jsonPath("$[1].verificationStatus").value("PENDING"));
        mockMvc.perform(get("/api/v1/users/" + userId + "/payout-accounts")
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)));

        assertThat(storedAccounts.stream().filter(row -> row.getDeletedAt() == null).count()).isEqualTo(2);
        assertThat(storedAccounts.stream().filter(MemberPayoutAccount::isDefaultAccount).count()).isEqualTo(1);
        verify(stripeConnectClient, never()).createAccountLink(any(), eq("account_onboarding"));
        verify(stripeConnectClient).createAccountLink(MAPPED_ACCOUNT_ID, "account_update");
    }

    @Test
    void foreignSummaryIsForbiddenAndPendingCannotBeDefault() throws Exception {
        stubMapping();
        when(stripeConnectClient.retrieveAccount(MAPPED_ACCOUNT_ID)).thenReturn(accountState(false, true));
        when(stripeConnectClient.listExternalBankAccounts(MAPPED_ACCOUNT_ID))
                .thenReturn(List.of(bank("ba_pending", "new", false)));
        String userId = member.getMemberUuid().toString();
        String authorization = LoginJwtTestSupport.bearer(member.getMemberUuid());
        syncAndReadAccountId(userId, authorization, "PENDING");
        UUID pendingId = storedAccounts.get(0).getAccountUuid();

        MemberPayoutAccount foreign = MemberPayoutAccount.create(
                UUID.randomUUID(),
                "acct_foreign",
                "ba_foreign");
        foreign.applyStripeSummary(bank("ba_foreign", "verified", true), "VERIFIED");
        foreign.markDefault();
        storedAccounts.add(foreign);

        mockMvc.perform(get("/api/v1/users/" + userId + "/payout-accounts/" + foreign.getAccountUuid())
                        .header("Authorization", authorization))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(4300));
        mockMvc.perform(put("/api/v1/users/" + userId + "/payout-accounts/" + pendingId + "/default")
                        .header("Authorization", authorization))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(4020));
        mockMvc.perform(get("/api/v1/users/" + userId + "/payout-accounts")
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].accountId").value(pendingId.toString()));
    }

    @Test
    void updateWithoutCompletedAccountIsRejected() throws Exception {
        String userId = member.getMemberUuid().toString();
        String authorization = LoginJwtTestSupport.bearer(member.getMemberUuid());

        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-account/onboarding-link")
                        .header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(UPDATE))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(4019));
        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-account/sync")
                        .header("Authorization", authorization))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(4201));
        verify(stripeConnectClient, never()).createAccountLink(any(), any());
        verify(stripeConnectClient, never()).retrieveAccount(any());
        verify(stripeConnectClient, never()).createExpressAccount(any(), any(), any());
    }

    @Test
    void externalAccountListIsStoredAndCurrencyDefaultVerifiedIsDefault() throws Exception {
        stubMapping();
        when(stripeConnectClient.retrieveAccount(MAPPED_ACCOUNT_ID)).thenReturn(accountState(true, false));
        when(stripeConnectClient.listExternalBankAccounts(MAPPED_ACCOUNT_ID)).thenReturn(List.of(
                bank("ba_first", "new", false),
                bank("ba_currency", "new", true),
                bank("ba_failed", "verification_failed", true),
                bank("ba_errored", "errored", true),
                bank("ba_token", "tokenized_account_number_deactivated", true),
                bank("ba_other", "verified", true),
                bank("ba_validated", "validated", false)));
        String userId = member.getMemberUuid().toString();
        String authorization = LoginJwtTestSupport.bearer(member.getMemberUuid());

        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-account/sync")
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(7)))
                .andExpect(content().string(not(containsString("account_number"))))
                .andExpect(content().string(not(containsString("\"verified\""))))
                .andExpect(content().string(not(containsString("\"validated\""))));

        assertThat(statusOf("ba_currency")).isEqualTo("VERIFIED");
        assertThat(statusOf("ba_first")).isEqualTo("VERIFIED");
        assertThat(statusOf("ba_failed")).isEqualTo("FAILED");
        assertThat(statusOf("ba_errored")).isEqualTo("FAILED");
        assertThat(statusOf("ba_token")).isEqualTo("PENDING");
        assertThat(statusOf("ba_other")).isEqualTo("VERIFIED");
        assertThat(statusOf("ba_validated")).isEqualTo("VERIFIED");
        assertThat(storedAccounts).allSatisfy(row -> assertThat(row.getVerificationStatus())
                .isIn("PENDING", "VERIFIED", "FAILED"));
        MemberPayoutAccount currency = row("ba_currency");
        assertThat(currency.isDefaultAccount()).isTrue();
        assertThat(currency.getHolderName()).isEqualTo("홍길동");
        assertThat(currency.getBankName()).isEqualTo("예시은행");
        assertThat(currency.getBankCode()).isEqualTo("004");
        assertThat(currency.getLast4()).isEqualTo("6789");
        assertThat(currency.getExternalAccountId()).isEqualTo("ba_currency");
        assertThat(row("ba_first").isDefaultAccount()).isFalse();
        assertThat(row("ba_failed").isDefaultAccount()).isFalse();
        assertThat(row("ba_errored").isDefaultAccount()).isFalse();
        assertThat(row("ba_token").isDefaultAccount()).isFalse();
        assertThat(row("ba_other").isDefaultAccount()).isFalse();
        assertThat(row("ba_validated").isDefaultAccount()).isFalse();
        mockMvc.perform(put("/api/v1/users/" + userId + "/payout-accounts/"
                        + row("ba_failed").getAccountUuid() + "/default")
                        .header("Authorization", authorization))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(4020));
        verify(stripeConnectClient).listExternalBankAccounts(MAPPED_ACCOUNT_ID);
    }

    @Test
    void firstVerifiedIsDefaultWhenNoneIsMarkedForCurrency() throws Exception {
        stubMapping();
        when(stripeConnectClient.retrieveAccount(MAPPED_ACCOUNT_ID)).thenReturn(accountState(true, false));
        when(stripeConnectClient.listExternalBankAccounts(MAPPED_ACCOUNT_ID)).thenReturn(List.of(
                bank("ba_first", "new", false),
                bank("ba_second", "new", false)));
        String userId = member.getMemberUuid().toString();
        String authorization = LoginJwtTestSupport.bearer(member.getMemberUuid());

        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-account/sync")
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)));

        assertThat(row("ba_first").isDefaultAccount()).isTrue();
        assertThat(row("ba_second").isDefaultAccount()).isFalse();
        assertThat(statusOf("ba_first")).isEqualTo("VERIFIED");
        assertThat(statusOf("ba_second")).isEqualTo("VERIFIED");
    }

    @Test
    void newWithoutActiveCapabilityOrWithCurrentlyDueStaysPending() throws Exception {
        stubMapping();
        when(stripeConnectClient.retrieveAccount(MAPPED_ACCOUNT_ID)).thenReturn(accountState(false, false));
        when(stripeConnectClient.listExternalBankAccounts(MAPPED_ACCOUNT_ID))
                .thenReturn(List.of(bank("ba_pending", "new", true)));
        String userId = member.getMemberUuid().toString();
        String authorization = LoginJwtTestSupport.bearer(member.getMemberUuid());

        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-account/sync")
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].verificationStatus").value("PENDING"))
                .andExpect(jsonPath("$[0].defaultAccount").value(false));

        when(stripeConnectClient.retrieveAccount(MAPPED_ACCOUNT_ID)).thenReturn(accountState(true, true));
        when(stripeConnectClient.listExternalBankAccounts(MAPPED_ACCOUNT_ID))
                .thenReturn(List.of(bank("ba_pending", "verified", true)));
        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-account/sync")
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].verificationStatus").value("PENDING"))
                .andExpect(jsonPath("$[0].defaultAccount").value(false));

        when(stripeConnectClient.retrieveAccount(MAPPED_ACCOUNT_ID)).thenReturn(accountState(false, false));
        when(stripeConnectClient.listExternalBankAccounts(MAPPED_ACCOUNT_ID))
                .thenReturn(List.of(bank("ba_pending", "validated", true)));
        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-account/sync")
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].verificationStatus").value("PENDING"))
                .andExpect(jsonPath("$[0].defaultAccount").value(false));
        assertThat(storedAccounts).noneMatch(MemberPayoutAccount::isDefaultAccount);
    }

    @Test
    void tokenAddsSecondBankAndLaterSyncKeepsBoth() throws Exception {
        stubMapping();
        when(stripeConnectClient.retrieveAccount(MAPPED_ACCOUNT_ID)).thenReturn(accountState(true, false));
        when(stripeConnectClient.createExternalBankAccount(MAPPED_ACCOUNT_ID, "btok_added"))
                .thenReturn(new StripeBankAccount(
                        "ba_added",
                        "홍길동",
                        "예시은행",
                        "110000000",
                        "9991",
                        "verified",
                        false));
        when(stripeConnectClient.listExternalBankAccounts(MAPPED_ACCOUNT_ID)).thenReturn(List.of(
                bank("ba_verified", "new", true),
                new StripeBankAccount(
                        "ba_added",
                        "홍길동",
                        "예시은행",
                        "110000000",
                        "9991",
                        "verified",
                        false)));
        String userId = member.getMemberUuid().toString();
        String authorization = LoginJwtTestSupport.bearer(member.getMemberUuid());
        String rawNumber = "000123456789";

        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-accounts")
                        .header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bankAccountToken\":\"btok_added\",\"accountNumber\":\"" + rawNumber + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.externalAccountId").value("ba_added"))
                .andExpect(jsonPath("$.verificationStatus").value("VERIFIED"))
                .andExpect(jsonPath("$.defaultAccount").value(false))
                .andExpect(jsonPath("$.last4").value("9991"))
                .andExpect(jsonPath("$.accountNumber").doesNotExist())
                .andExpect(content().string(not(containsString(rawNumber))))
                .andExpect(content().string(not(containsString("btok_added"))));

        UUID firstId = row("ba_verified").getAccountUuid();
        UUID secondId = row("ba_added").getAccountUuid();
        assertThat(firstId).isNotEqualTo(secondId);
        mockMvc.perform(get("/api/v1/users/" + userId + "/payout-accounts")
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(content().string(not(containsString(rawNumber))));
        mockMvc.perform(get("/api/v1/users/" + userId + "/payout-accounts/" + firstId)
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.externalAccountId").value("ba_verified"))
                .andExpect(jsonPath("$.verificationStatus").value("VERIFIED"));
        mockMvc.perform(get("/api/v1/users/" + userId + "/payout-accounts/" + secondId)
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.externalAccountId").value("ba_added"))
                .andExpect(jsonPath("$.verificationStatus").value("VERIFIED"));

        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-account/sync")
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)));
        assertThat(row("ba_verified").getAccountUuid()).isEqualTo(firstId);
        assertThat(row("ba_added").getAccountUuid()).isEqualTo(secondId);
        assertThat(row("ba_verified").getDeletedAt()).isNull();
        assertThat(row("ba_added").getDeletedAt()).isNull();
        assertThat(storedAccounts).hasSize(2);
        verify(stripeConnectClient).createExternalBankAccount(MAPPED_ACCOUNT_ID, "btok_added");
    }

    @Test
    void rawAccountNumberIsNotSentToStripe() throws Exception {
        stubMapping();
        when(stripeConnectClient.retrieveAccount(MAPPED_ACCOUNT_ID)).thenReturn(accountState(true, false));
        String userId = member.getMemberUuid().toString();
        String authorization = LoginJwtTestSupport.bearer(member.getMemberUuid());

        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-accounts")
                        .header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bankAccountToken\":\"000123456789\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4000));
        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-accounts")
                        .header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4000));

        verify(stripeConnectClient, never()).createExternalBankAccount(any(), any());
        verify(stripeConnectClient, never()).listExternalBankAccounts(any());
        assertThat(storedAccounts).isEmpty();
    }

    @Test
    void addBankRequiresCompletedMapping() throws Exception {
        String userId = member.getMemberUuid().toString();
        String authorization = LoginJwtTestSupport.bearer(member.getMemberUuid());

        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-accounts")
                        .header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bankAccountToken\":\"btok_added\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(4201));

        stubMapping();
        when(stripeConnectClient.retrieveAccount(MAPPED_ACCOUNT_ID)).thenReturn(accountState(true, true));
        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-accounts")
                        .header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bankAccountToken\":\"btok_added\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(4019));

        when(stripeConnectClient.retrieveAccount(MAPPED_ACCOUNT_ID)).thenReturn(accountState(true, false));
        when(stripeConnectClient.createExternalBankAccount(MAPPED_ACCOUNT_ID, "btok_added"))
                .thenThrow(new StripeConnectException());
        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-accounts")
                        .header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bankAccountToken\":\"btok_added\"}"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value(5020))
                .andExpect(content().string(not(containsString("btok_added"))));

        verify(stripeConnectClient, never()).listExternalBankAccounts(any());
        assertThat(storedAccounts).isEmpty();
    }

    @Test
    void bankMissingFromLaterListIsSoftDeleted() throws Exception {
        stubMapping();
        when(stripeConnectClient.retrieveAccount(MAPPED_ACCOUNT_ID)).thenReturn(accountState(true, false));
        when(stripeConnectClient.listExternalBankAccounts(MAPPED_ACCOUNT_ID)).thenReturn(List.of(
                bank("ba_keep", "new", true),
                bank("ba_gone", "new", false)));
        String userId = member.getMemberUuid().toString();
        String authorization = LoginJwtTestSupport.bearer(member.getMemberUuid());

        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-account/sync")
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)));

        when(stripeConnectClient.listExternalBankAccounts(MAPPED_ACCOUNT_ID))
                .thenReturn(List.of(bank("ba_keep", "new", true)));
        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-account/sync")
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].externalAccountId").value("ba_keep"));

        assertThat(row("ba_gone").getDeletedAt()).isNotNull();
        assertThat(row("ba_keep").getDeletedAt()).isNull();
    }

    @Test
    void externalAccountListFailureDoesNotStoreRows() throws Exception {
        stubMapping();
        when(stripeConnectClient.retrieveAccount(MAPPED_ACCOUNT_ID)).thenReturn(accountState(true, false));
        when(stripeConnectClient.listExternalBankAccounts(MAPPED_ACCOUNT_ID))
                .thenThrow(new StripeConnectException());
        String userId = member.getMemberUuid().toString();
        String authorization = LoginJwtTestSupport.bearer(member.getMemberUuid());

        mockMvc.perform(get("/api/v1/users/" + userId + "/payout-account/status")
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.registrationStatus").value("COMPLETE"));
        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-account/sync")
                        .header("Authorization", authorization))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value(5020));
        assertThat(storedAccounts).isEmpty();
        verify(payoutAccountRepository, never()).saveAndFlush(any());
    }

    @Test
    void externalAccountListWithoutBanksDoesNotStoreRows() throws Exception {
        stubMapping();
        when(stripeConnectClient.retrieveAccount(MAPPED_ACCOUNT_ID)).thenReturn(accountState(true, false));
        when(stripeConnectClient.listExternalBankAccounts(MAPPED_ACCOUNT_ID)).thenReturn(List.of());
        String userId = member.getMemberUuid().toString();
        String authorization = LoginJwtTestSupport.bearer(member.getMemberUuid());

        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-account/sync")
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
        assertThat(storedAccounts).isEmpty();
        verify(payoutAccountRepository, never()).saveAndFlush(any());
    }

    @Test
    void emptyExternalAccountListSoftDeletesTheStoredRow() throws Exception {
        stubMapping();
        when(stripeConnectClient.retrieveAccount(MAPPED_ACCOUNT_ID)).thenReturn(accountState(true, false));
        MemberPayoutAccount existing = storedActiveRow("ba_stored");
        when(stripeConnectClient.listExternalBankAccounts(MAPPED_ACCOUNT_ID)).thenReturn(List.of());
        String userId = member.getMemberUuid().toString();
        String authorization = LoginJwtTestSupport.bearer(member.getMemberUuid());

        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-account/sync")
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));

        assertThat(existing.getDeletedAt()).isNotNull();
        assertThat(storedAccounts).hasSize(1);
        mockMvc.perform(get("/api/v1/users/" + userId + "/payout-accounts")
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void externalAccountListFailureKeepsTheStoredRow() throws Exception {
        stubMapping();
        when(stripeConnectClient.retrieveAccount(MAPPED_ACCOUNT_ID)).thenReturn(accountState(true, false));
        MemberPayoutAccount existing = storedActiveRow("ba_stored");
        when(stripeConnectClient.listExternalBankAccounts(MAPPED_ACCOUNT_ID))
                .thenThrow(new StripeConnectException());
        String userId = member.getMemberUuid().toString();
        String authorization = LoginJwtTestSupport.bearer(member.getMemberUuid());

        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-account/sync")
                        .header("Authorization", authorization))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value(5020));

        assertThat(existing.getDeletedAt()).isNull();
        mockMvc.perform(get("/api/v1/users/" + userId + "/payout-accounts")
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    void externalAccountListWithoutBankIdsKeepsTheStoredRow() throws Exception {
        stubMapping();
        when(stripeConnectClient.retrieveAccount(MAPPED_ACCOUNT_ID)).thenReturn(accountState(true, false));
        MemberPayoutAccount existing = storedActiveRow("ba_stored");
        when(stripeConnectClient.listExternalBankAccounts(MAPPED_ACCOUNT_ID))
                .thenReturn(List.of(bank("card_1", "new", true)));
        String userId = member.getMemberUuid().toString();
        String authorization = LoginJwtTestSupport.bearer(member.getMemberUuid());

        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-account/sync")
                        .header("Authorization", authorization))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value(5020));

        assertThat(existing.getDeletedAt()).isNull();
        assertThat(storedAccounts).hasSize(1);
        assertThat(storedAccounts.get(0).getExternalAccountId()).isEqualTo("ba_stored");
    }

    @Test
    void deleteSoftDeletesOnlyAfterStripeAccepts() throws Exception {
        stubMapping();
        when(stripeConnectClient.retrieveAccount(MAPPED_ACCOUNT_ID)).thenReturn(accountState(true, false));
        when(stripeConnectClient.listExternalBankAccounts(MAPPED_ACCOUNT_ID))
                .thenReturn(List.of(bank("ba_verified", "new", true)));
        String userId = member.getMemberUuid().toString();
        String authorization = LoginJwtTestSupport.bearer(member.getMemberUuid());
        String accountId = syncAndReadAccountId(userId, authorization, "VERIFIED");

        mockMvc.perform(delete("/api/v1/users/" + userId + "/payout-accounts/" + accountId)
                        .header("Authorization", authorization))
                .andExpect(status().isNoContent());

        verify(stripeConnectClient).deleteExternalBankAccount(MAPPED_ACCOUNT_ID, "ba_verified");
        assertThat(row("ba_verified").getDeletedAt()).isNotNull();
        mockMvc.perform(get("/api/v1/users/" + userId + "/payout-accounts")
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void stripeDeleteRejectionKeepsTheLocalRow() throws Exception {
        stubMapping();
        when(stripeConnectClient.retrieveAccount(MAPPED_ACCOUNT_ID)).thenReturn(accountState(true, false));
        when(stripeConnectClient.listExternalBankAccounts(MAPPED_ACCOUNT_ID))
                .thenReturn(List.of(bank("ba_verified", "new", true)));
        doThrow(new StripeConnectException())
                .when(stripeConnectClient)
                .deleteExternalBankAccount(MAPPED_ACCOUNT_ID, "ba_verified");
        String userId = member.getMemberUuid().toString();
        String authorization = LoginJwtTestSupport.bearer(member.getMemberUuid());
        String accountId = syncAndReadAccountId(userId, authorization, "VERIFIED");

        mockMvc.perform(delete("/api/v1/users/" + userId + "/payout-accounts/" + accountId)
                        .header("Authorization", authorization))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value(5020));

        verify(stripeConnectClient).deleteExternalBankAccount(MAPPED_ACCOUNT_ID, "ba_verified");
        assertThat(row("ba_verified").getDeletedAt()).isNull();
        mockMvc.perform(get("/api/v1/users/" + userId + "/payout-accounts")
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    void stripeFailureDoesNotReportComplete() throws Exception {
        stubMapping();
        when(stripeConnectClient.createAccountLink(MAPPED_ACCOUNT_ID, "account_onboarding"))
                .thenThrow(new StripeConnectException());
        when(stripeConnectClient.retrieveAccount(MAPPED_ACCOUNT_ID)).thenThrow(new StripeConnectException());
        String userId = member.getMemberUuid().toString();
        String authorization = LoginJwtTestSupport.bearer(member.getMemberUuid());

        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-account/onboarding-link")
                        .header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ONBOARD))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value(5020))
                .andExpect(content().string(not(containsString(MAPPED_ACCOUNT_ID))));
        mockMvc.perform(get("/api/v1/users/" + userId + "/payout-account/status")
                        .header("Authorization", authorization))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value(5020))
                .andExpect(jsonPath("$.registrationStatus").doesNotExist());
        assertThat(storedAccounts).isEmpty();
    }

    private String syncAndReadAccountId(String userId, String authorization, String verificationStatus)
            throws Exception {
        String body = mockMvc.perform(post("/api/v1/users/" + userId + "/payout-account/sync")
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].verificationStatus").value(verificationStatus))
                .andExpect(jsonPath("$[0].stripeAccountId").value(MAPPED_ACCOUNT_ID))
                .andExpect(jsonPath("$[0].externalAccountId").value(
                        "VERIFIED".equals(verificationStatus) ? "ba_verified" : "ba_pending"))
                .andExpect(jsonPath("$[0].last4").value("6789"))
                .andExpect(jsonPath("$[0].accountNumber").doesNotExist())
                .andReturn()
                .getResponse()
                .getContentAsString();
        int marker = body.indexOf("\"accountId\":\"");
        return body.substring(marker + 13, marker + 13 + 36);
    }

    private void stubMapping() {
        MemberStripeAccount mapping = MemberStripeAccount.create(member.getMemberUuid(), MAPPED_ACCOUNT_ID);
        when(mappingRepository.findByMemberUuid(member.getMemberUuid())).thenReturn(Optional.of(mapping));
    }

    private MemberPayoutAccount storedActiveRow(String externalAccountId) {
        MemberPayoutAccount existing = MemberPayoutAccount.create(
                member.getMemberUuid(),
                MAPPED_ACCOUNT_ID,
                externalAccountId);
        existing.applyStripeSummary(bank(externalAccountId, "new", true), "VERIFIED");
        remember(existing);
        return existing;
    }

    private void remember(MemberPayoutAccount row) {
        storedAccounts.removeIf(existing -> existing.getAccountUuid().equals(row.getAccountUuid()));
        storedAccounts.add(row);
    }

    private String statusOf(String externalAccountId) {
        return row(externalAccountId).getVerificationStatus();
    }

    private MemberPayoutAccount row(String externalAccountId) {
        return storedAccounts.stream()
                .filter(account -> externalAccountId.equals(account.getExternalAccountId()))
                .findFirst()
                .orElseThrow();
    }

    private static StripeConnectedAccount accountState(boolean recipientActive, boolean currentlyDue) {
        return StripeConnectedAccount.withoutBankSummary(recipientActive, currentlyDue);
    }

    private static StripeBankAccount bank(String externalAccountId, String status, boolean defaultForCurrency) {
        return new StripeBankAccount(
                externalAccountId,
                "홍길동",
                "예시은행",
                "004",
                "6789",
                status,
                defaultForCurrency);
    }
}
