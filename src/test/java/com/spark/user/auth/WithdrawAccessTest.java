package com.spark.user.auth;

import com.jayway.jsonpath.JsonPath;
import com.spark.user.common.crypto.BCryptOneWayHasher;
import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
import com.spark.user.email.entity.EmailChallenge;
import com.spark.user.email.service.EmailVerificationService;
import com.spark.user.member.entity.Member;
import com.spark.user.member.entity.MemberCredential;
import com.spark.user.member.repository.MemberCredentialRepository;
import com.spark.user.member.repository.MemberRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("standalone")
@Import(NonDatabaseTransactionConfig.class)
class WithdrawAccessTest {

    private static final String EMAIL = "withdraw-access@example.com";
    private static final String PASSWORD = "Password123!";

    @DynamicPropertySource
    static void jwtProperties(DynamicPropertyRegistry registry) {
        LoginJwtTestSupport.registerConnected(registry);
    }

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private MemberRepository memberRepository;

    @MockitoBean
    private MemberCredentialRepository credentialRepository;

    @MockitoBean
    private EmailVerificationService emailVerificationService;

    private Member member;

    @BeforeEach
    void storeMember() {
        member = Member.createForSignup(EMAIL, "respark", "ko");
        String passwordHash = new BCryptOneWayHasher().hash(PASSWORD);
        when(memberRepository.findByEmail(EMAIL)).thenReturn(Optional.of(member));
        when(memberRepository.findByMemberUuid(member.getMemberUuid())).thenReturn(Optional.of(member));
        when(memberRepository.findByMemberUuidForUpdate(member.getMemberUuid())).thenReturn(Optional.of(member));
        when(memberRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        MemberCredential credential = MemberCredential.create(member.getMemberUuid(), passwordHash);
        when(credentialRepository.findById(member.getMemberUuid())).thenReturn(Optional.of(credential));
        when(credentialRepository.findByMemberUuidForUpdate(member.getMemberUuid()))
                .thenReturn(Optional.of(credential));
    }

    @Test
    void withdrawnMemberCannotLoginOrReuseAccessToken() throws Exception {
        MvcResult login = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType("application/json")
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(EMAIL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(header().exists("Authorization"))
                .andReturn();
        String authorization = login.getResponse().getHeader("Authorization");
        String userId = JsonPath.read(login.getResponse().getContentAsString(), "$.userId");
        assertThat(authorization).startsWith("Bearer ");

        when(emailVerificationService.requireConsumableProof(EMAIL, "WITHDRAW", "wrong-token"))
                .thenThrow(new BusinessException(ErrorCode.EMAIL_NOT_VERIFIED));
        mockMvc.perform(delete("/api/v1/users/" + userId)
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content(withdrawJson(PASSWORD, "wrong-token")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4004));
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType("application/json")
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(EMAIL, PASSWORD)))
                .andExpect(status().isOk());

        EmailChallenge proof = EmailChallenge.issue(
                EMAIL,
                "WITHDRAW",
                "hash",
                LocalDateTime.of(2026, 12, 6, 12, 0));
        proof.consume(LocalDateTime.of(2026, 12, 6, 11, 50));
        when(emailVerificationService.requireConsumableProof(EMAIL, "WITHDRAW", "good-token"))
                .thenReturn(proof);
        mockMvc.perform(delete("/api/v1/users/" + userId)
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content(withdrawJson("wrong-password", "good-token")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4100));
        verify(emailVerificationService, never()).consumeSignupProof(any(), any());
        assertThat(member.getStatus()).isEqualTo("ACTIVE");

        mockMvc.perform(delete("/api/v1/users/" + userId)
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content(withdrawJson(PASSWORD, "good-token")))
                .andExpect(status().isNoContent());
        assertThat(member.getStatus()).isEqualTo("WITHDRAWN");
        assertThat(member.getWithdrawnAt()).isNotNull();
        verify(emailVerificationService).consumeSignupProof(proof, member.getMemberUuid());

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType("application/json")
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(EMAIL, PASSWORD)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4102))
                .andExpect(header().doesNotExist("Authorization"));
        mockMvc.perform(get("/api/v1/users/" + userId).header("Authorization", authorization))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4102));
    }

    private static String withdrawJson(String currentPassword, String token) {
        return """
                {"currentPassword":"%s","verificationToken":"%s"}
                """.formatted(currentPassword, token);
    }
}
