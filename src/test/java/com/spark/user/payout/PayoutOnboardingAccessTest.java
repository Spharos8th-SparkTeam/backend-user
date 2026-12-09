package com.spark.user.payout;

import com.spark.user.auth.LoginJwtTestSupport;
import com.spark.user.member.entity.Member;
import com.spark.user.member.repository.MemberRepository;
import com.spark.user.payout.entity.MemberStripeAccount;
import com.spark.user.payout.repository.MemberStripeAccountRepository;
import com.spark.user.payout.stripe.StripeAccountLink;
import com.spark.user.payout.stripe.StripeConnectClient;
import com.spark.user.payout.stripe.StripeConnectException;
import com.spark.user.payout.stripe.StripeConnectedAccount;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("standalone")
class PayoutOnboardingAccessTest {

    private static final String SERVICE_TOKEN = "test-service-token";
    private static final String MAPPED_ACCOUNT_ID = "acct_test_double";
    private static final String CLIENT_ACCOUNT_ID = "acct_from_client";
    private static final String LINK_URL = "https://connect.stripe.test/setup/example";
    private static final Instant EXPIRES_AT = Instant.parse("2030-01-01T00:05:00Z");

    @DynamicPropertySource
    static void jwtProperties(DynamicPropertyRegistry registry) {
        LoginJwtTestSupport.registerConnected(registry);
        registry.add("INTERNAL_SERVICE_TOKEN", () -> SERVICE_TOKEN);
    }

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private MemberRepository memberRepository;

    @MockitoBean
    private MemberStripeAccountRepository mappingRepository;

    @MockitoBean
    private StripeConnectClient stripeConnectClient;

    private Member member;

    @BeforeEach
    void stubMemberWithoutMapping() {
        member = Member.createForSignup("payout-owner@example.com", "payoutOwner", "ko");
        lenient().when(memberRepository.findByMemberUuid(member.getMemberUuid()))
                .thenReturn(Optional.of(member));
        lenient().when(mappingRepository.findByMemberUuid(any())).thenReturn(Optional.empty());
    }

    @Test
    void anonymousStatusAndLinkAreUnauthorized() throws Exception {
        String userId = member.getMemberUuid().toString();

        mockMvc.perform(get("/api/v1/users/" + userId + "/payout-account/status"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4103));
        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-account/onboarding-link"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4103));
        verify(stripeConnectClient, never()).createOnboardingLink(any());
        verify(stripeConnectClient, never()).retrieveAccount(any());
    }

    @Test
    void otherMemberIsForbidden() throws Exception {
        String otherUserId = UUID.randomUUID().toString();
        String authorization = LoginJwtTestSupport.bearer(member.getMemberUuid());

        mockMvc.perform(get("/api/v1/users/" + otherUserId + "/payout-account/status")
                        .header("Authorization", authorization))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(4300));
        mockMvc.perform(post("/api/v1/users/" + otherUserId + "/payout-account/onboarding-link")
                        .header("Authorization", authorization))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(4300));
        verify(stripeConnectClient, never()).createOnboardingLink(any());
    }

    @Test
    void missingMemberIsNotFound() throws Exception {
        String userId = member.getMemberUuid().toString();
        when(memberRepository.findByMemberUuid(member.getMemberUuid())).thenReturn(Optional.empty());
        String authorization = LoginJwtTestSupport.bearer(member.getMemberUuid());

        mockMvc.perform(get("/api/v1/users/" + userId + "/payout-account/status")
                        .header("Authorization", authorization))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value(4200))
                .andExpect(jsonPath("$.message").value("회원 정보를 찾을 수 없습니다."));
        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-account/onboarding-link")
                        .header("Authorization", authorization))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(4200));
        verify(stripeConnectClient, never()).createOnboardingLink(any());
        verify(stripeConnectClient, never()).retrieveAccount(any());
        verify(mappingRepository, never()).save(any());
    }

    @Test
    void missingMappingIsUnregisteredAndLinkFails() throws Exception {
        String userId = member.getMemberUuid().toString();
        String authorization = LoginJwtTestSupport.bearer(member.getMemberUuid());

        mockMvc.perform(get("/api/v1/users/" + userId + "/payout-account/status")
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(userId))
                .andExpect(jsonPath("$.registrationStatus").value("UNREGISTERED"));
        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-account/onboarding-link")
                        .header("Authorization", authorization))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value(4201))
                .andExpect(jsonPath("$.message").value("정산 계좌가 등록되어 있지 않습니다."));
        verify(stripeConnectClient, never()).createOnboardingLink(any());
        verify(stripeConnectClient, never()).retrieveAccount(any());
        verify(mappingRepository, never()).save(any());
    }

    @Test
    void linkReusesMappedAccountAndIncompleteReturnIsNotComplete() throws Exception {
        stubMapping();
        when(stripeConnectClient.createOnboardingLink(MAPPED_ACCOUNT_ID))
                .thenReturn(new StripeAccountLink(LINK_URL, EXPIRES_AT));
        when(stripeConnectClient.retrieveAccount(MAPPED_ACCOUNT_ID))
                .thenReturn(new StripeConnectedAccount(false, false, true));
        String userId = member.getMemberUuid().toString();
        String authorization = LoginJwtTestSupport.bearer(member.getMemberUuid());

        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-account/onboarding-link")
                        .header("Authorization", authorization))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.url").value(LINK_URL))
                .andExpect(jsonPath("$.expiresAt").value("2030-01-01T00:05:00Z"))
                .andExpect(content().string(not(containsString(MAPPED_ACCOUNT_ID))));
        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-account/onboarding-link")
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content("{\"stripeAccountId\":\"" + CLIENT_ACCOUNT_ID + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.url").value(LINK_URL))
                .andExpect(content().string(not(containsString(CLIENT_ACCOUNT_ID))))
                .andExpect(content().string(not(containsString(MAPPED_ACCOUNT_ID))));
        mockMvc.perform(get("/api/v1/users/" + userId + "/payout-account/status")
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.registrationStatus").value("INCOMPLETE"))
                .andExpect(content().string(not(containsString("acct_"))));
        when(stripeConnectClient.retrieveAccount(MAPPED_ACCOUNT_ID))
                .thenReturn(new StripeConnectedAccount(true, true, false));
        mockMvc.perform(get("/api/v1/users/" + userId + "/payout-account/status")
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.registrationStatus").value("COMPLETE"))
                .andExpect(jsonPath("$.stripeAccountId").doesNotExist())
                .andExpect(content().string(not(containsString("acct_"))));

        verify(stripeConnectClient, times(2)).createOnboardingLink(eq(MAPPED_ACCOUNT_ID));
        verify(stripeConnectClient, never()).createOnboardingLink(eq(CLIENT_ACCOUNT_ID));
        verify(stripeConnectClient, times(2)).retrieveAccount(eq(MAPPED_ACCOUNT_ID));
        verify(mappingRepository, never()).save(any());
    }

    @Test
    void stripeFailureDoesNotReportComplete() throws Exception {
        stubMapping();
        when(stripeConnectClient.createOnboardingLink(MAPPED_ACCOUNT_ID)).thenThrow(new StripeConnectException());
        when(stripeConnectClient.retrieveAccount(MAPPED_ACCOUNT_ID)).thenThrow(new StripeConnectException());
        String userId = member.getMemberUuid().toString();
        String authorization = LoginJwtTestSupport.bearer(member.getMemberUuid());

        mockMvc.perform(post("/api/v1/users/" + userId + "/payout-account/onboarding-link")
                        .header("Authorization", authorization))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.status").value(502))
                .andExpect(jsonPath("$.code").value(5020))
                .andExpect(jsonPath("$.message").value("정산 계좌 온보딩을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요."))
                .andExpect(content().string(not(containsString(MAPPED_ACCOUNT_ID))));
        mockMvc.perform(get("/api/v1/users/" + userId + "/payout-account/status")
                        .header("Authorization", authorization))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value(5020))
                .andExpect(jsonPath("$.registrationStatus").doesNotExist());
    }

    @Test
    void browserLoginDoesNotOpenInternalLookup() throws Exception {
        String userId = member.getMemberUuid().toString();
        String authorization = LoginJwtTestSupport.bearer(member.getMemberUuid());

        mockMvc.perform(get("/internal/api/v1/users/" + userId + "/payout-account"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4106));
        mockMvc.perform(get("/internal/api/v1/users/" + userId + "/payout-account")
                        .header("Authorization", authorization))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4106));
        mockMvc.perform(get("/internal/api/v1/users/" + userId + "/payout-account")
                        .header("X-Service-Token", "wrong-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4106));
        verify(stripeConnectClient, never()).retrieveAccount(any());
    }

    @Test
    void missingMappingSkipsStripe() throws Exception {
        String otherUserId = UUID.randomUUID().toString();
        String authorization = LoginJwtTestSupport.bearer(member.getMemberUuid());

        mockMvc.perform(get("/internal/api/v1/users/" + otherUserId + "/payout-account")
                        .header("X-Service-Token", SERVICE_TOKEN)
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(otherUserId))
                .andExpect(jsonPath("$.registrationStatus").value("UNREGISTERED"))
                .andExpect(jsonPath("$.stripeAccountId").value(nullValue()))
                .andExpect(jsonPath("$.holderName").value(nullValue()))
                .andExpect(jsonPath("$.bankName").value(nullValue()))
                .andExpect(jsonPath("$.last4").value(nullValue()));
        verify(stripeConnectClient, never()).retrieveAccount(any());
        verify(mappingRepository, never()).save(any());
    }

    @Test
    void mappedAccountReportsStatusFromStripeGet() throws Exception {
        stubMapping();
        when(stripeConnectClient.retrieveAccount(MAPPED_ACCOUNT_ID))
                .thenReturn(new StripeConnectedAccount(true, true, true, null, null, null));
        String userId = member.getMemberUuid().toString();

        mockMvc.perform(get("/internal/api/v1/users/" + userId + "/payout-account")
                        .header("X-Service-Token", SERVICE_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.registrationStatus").value("INCOMPLETE"))
                .andExpect(jsonPath("$.stripeAccountId").value(MAPPED_ACCOUNT_ID))
                .andExpect(jsonPath("$.holderName").value(nullValue()))
                .andExpect(jsonPath("$.bankName").value(nullValue()))
                .andExpect(jsonPath("$.last4").value(nullValue()))
                .andExpect(content().string(not(containsString("ba_"))));

        when(stripeConnectClient.retrieveAccount(MAPPED_ACCOUNT_ID))
                .thenReturn(new StripeConnectedAccount(true, true, false, "홍길동", "예시은행", "6789"));
        mockMvc.perform(get("/internal/api/v1/users/" + userId + "/payout-account")
                        .header("X-Service-Token", SERVICE_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.registrationStatus").value("COMPLETE"))
                .andExpect(jsonPath("$.stripeAccountId").value(MAPPED_ACCOUNT_ID))
                .andExpect(jsonPath("$.holderName").value("홍길동"))
                .andExpect(jsonPath("$.bankName").value("예시은행"))
                .andExpect(jsonPath("$.last4").value("6789"))
                .andExpect(content().string(not(containsString("ba_"))));

        verify(stripeConnectClient, times(2)).retrieveAccount(eq(MAPPED_ACCOUNT_ID));
        verify(mappingRepository, never()).save(any());
    }

    @Test
    void ownStatusOmitsStripeAccountId() throws Exception {
        stubMapping();
        when(stripeConnectClient.retrieveAccount(MAPPED_ACCOUNT_ID))
                .thenReturn(new StripeConnectedAccount(true, true, false, "홍길동", "예시은행", "6789"));
        String userId = member.getMemberUuid().toString();
        String authorization = LoginJwtTestSupport.bearer(member.getMemberUuid());

        mockMvc.perform(get("/api/v1/users/" + userId + "/payout-account/status")
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.registrationStatus").value("COMPLETE"))
                .andExpect(jsonPath("$.stripeAccountId").doesNotExist())
                .andExpect(jsonPath("$.holderName").doesNotExist())
                .andExpect(jsonPath("$.bankName").doesNotExist())
                .andExpect(jsonPath("$.last4").doesNotExist())
                .andExpect(content().string(not(containsString("acct_"))));
    }

    private void stubMapping() {
        MemberStripeAccount mapping = mock(MemberStripeAccount.class);
        when(mapping.getStripeAccountId()).thenReturn(MAPPED_ACCOUNT_ID);
        when(mappingRepository.findByMemberUuid(member.getMemberUuid())).thenReturn(Optional.of(mapping));
    }
}
