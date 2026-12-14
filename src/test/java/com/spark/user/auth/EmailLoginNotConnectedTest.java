package com.spark.user.auth;

import com.spark.user.common.crypto.BCryptOneWayHasher;
import com.spark.user.member.entity.Member;
import com.spark.user.member.entity.MemberCredential;
import com.spark.user.member.repository.MemberCredentialRepository;
import com.spark.user.member.repository.MemberRepository;
import com.spark.user.user.service.UserService;
import jakarta.servlet.ServletException;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("standalone")
@Import(NonDatabaseTransactionConfig.class)
class EmailLoginNotConnectedTest {

    @DynamicPropertySource
    static void legacyRsaProperties(DynamicPropertyRegistry registry) {
        registry.add("JWT_PRIVATE_KEY", () -> "legacy-private");
        registry.add("JWT_PUBLIC_KEY", () -> "legacy-public");
        registry.add(Hs256LoginAccessToken.SECRET, () -> "");
        registry.add(Hs256LoginAccessToken.ISSUER, () -> "http://user-service.test");
        registry.add(Hs256LoginAccessToken.AUDIENCE, () -> "respark-local");
        registry.add(Hs256LoginAccessToken.TTL, () -> "PT15M");
    }

    private static final String EMAIL = "login-not-connected@example.com";
    private static final String PASSWORD = "Password123!";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private MemberRepository memberRepository;

    @MockitoBean
    private MemberCredentialRepository credentialRepository;

    @MockitoSpyBean
    private UserService userService;

    @BeforeEach
    void storeMatchingCredential() {
        Member member = Member.createForSignup(EMAIL, "respark", "ko");
        String passwordHash = new BCryptOneWayHasher().hash(PASSWORD);
        lenient().when(memberRepository.findByEmail(EMAIL)).thenReturn(Optional.of(member));
        MemberCredential credential = MemberCredential.create(member.getMemberUuid(), passwordHash);
        lenient().when(credentialRepository.findById(member.getMemberUuid()))
                .thenReturn(Optional.of(credential));
        lenient().when(credentialRepository.findByMemberUuidForUpdate(member.getMemberUuid()))
                .thenReturn(Optional.of(credential));
    }

    @Test
    void doesNotReturnSuccessProfileWhenTokenIssuanceIsNotConnected() {
        assertThatThrownBy(() -> mockMvc.perform(post("/api/v1/auth/login")
                        .contentType("application/json")
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(EMAIL, PASSWORD)))
                        .andReturn())
                .isInstanceOf(ServletException.class)
                .cause()
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("로그인 토큰 발급이 연결되지 않았습니다.");
    }

    @Test
    void profileLookupWithoutTokenIsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/v1/users/" + UUID.randomUUID()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value(4103))
                .andExpect(jsonPath("$.message").value("로그인이 필요합니다."));
        mockMvc.perform(head("/api/v1/users/" + UUID.randomUUID()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value(4103))
                .andExpect(jsonPath("$.message").value("로그인이 필요합니다."));
        mockMvc.perform(post("/api/v1/auth/password/reset")
                        .contentType("application/json")
                        .content("""
                                {"email":"user@example.com","password":"NewPassword1!"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4004));
        verify(userService, never()).getUser(any());
    }

    @Test
    void signupPathsStayOpenWhenJwtIsNotConfigured() throws Exception {
        mockMvc.perform(post("/api/v1/email/verifications")
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/auth/social/login")
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/auth/social/signup")
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isBadRequest());
        assertThatThrownBy(() -> mockMvc.perform(get("/api/v1/terms")).andReturn())
                .isInstanceOf(ServletException.class)
                .cause()
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("약관 저장소가 없습니다. local 또는 dev 프로필이 필요합니다.");
        assertThatThrownBy(() -> mockMvc.perform(head("/api/v1/terms")).andReturn())
                .isInstanceOf(ServletException.class)
                .cause()
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("약관 저장소가 없습니다. local 또는 dev 프로필이 필요합니다.");
    }
}
