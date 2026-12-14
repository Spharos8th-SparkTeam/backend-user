package com.spark.user.auth;

import com.spark.user.common.crypto.BCryptOneWayHasher;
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

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.Mockito.lenient;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("standalone")
@Import(NonDatabaseTransactionConfig.class)
class RefreshSessionAccessTest {

    private static final String EMAIL = "refresh-access@example.com";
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

    private Member member;

    @BeforeEach
    void storeMember() {
        member = Member.createForSignup(EMAIL, "respark", "ko");
        lenient().when(memberRepository.findByEmail(EMAIL)).thenReturn(Optional.of(member));
        lenient().when(memberRepository.findByMemberUuid(member.getMemberUuid())).thenReturn(Optional.of(member));
        MemberCredential credential = MemberCredential.create(
                member.getMemberUuid(),
                new BCryptOneWayHasher().hash(PASSWORD));
        lenient().when(credentialRepository.findById(member.getMemberUuid())).thenReturn(Optional.of(credential));
        lenient().when(credentialRepository.findByMemberUuidForUpdate(member.getMemberUuid()))
                .thenReturn(Optional.of(credential));
    }

    @Test
    void loginKeepsProfileBodyAndPutsRefreshOnHeader() throws Exception {
        MvcResult login = login();
        String refreshToken = refreshHeader(login);
        String body = login.getResponse().getContentAsString();

        assertThat(body.contains(refreshToken)).isFalse();
        assertThat(login.getResponse().getHeader("Cache-Control")).isEqualTo("no-store");
    }

    @Test
    void expiredAccessTokenCanRefreshUntilReuseRevokesSession() throws Exception {
        String first = refreshHeader(login());

        MvcResult refreshed = mockMvc.perform(post("/api/v1/auth/refresh")
                        .header("Authorization", "Bearer " + LoginJwtTestSupport.expiredToken(member.getMemberUuid()))
                        .header(RefreshTokenHeader.NAME, first))
                .andExpect(status().isOk())
                .andExpect(header().string("Authorization", startsWith("Bearer ")))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.userId").value(member.getMemberUuid().toString()))
                .andReturn();
        String second = refreshHeader(refreshed);
        assertThat(second.equals(first)).isFalse();
        assertThat(refreshed.getResponse().getContentAsString().contains(second)).isFalse();

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header(RefreshTokenHeader.NAME, first))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4105))
                .andExpect(header().doesNotExist("Authorization"))
                .andExpect(header().doesNotExist(RefreshTokenHeader.NAME));
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header(RefreshTokenHeader.NAME, second))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4105));
    }

    @Test
    void logoutIsIdempotentAndLeavesAnotherSession() throws Exception {
        String current = refreshHeader(login());
        String other = refreshHeader(login());

        mockMvc.perform(post("/api/v1/auth/logout")
                        .header(RefreshTokenHeader.NAME, current))
                .andExpect(status().isNoContent());
        mockMvc.perform(post("/api/v1/auth/logout")
                        .header(RefreshTokenHeader.NAME, current))
                .andExpect(status().isNoContent());
        mockMvc.perform(post("/api/v1/auth/logout"))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header(RefreshTokenHeader.NAME, current))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4105));
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header(RefreshTokenHeader.NAME, other))
                .andExpect(status().isOk())
                .andExpect(header().string("Authorization", startsWith("Bearer ")));
    }

    @Test
    void missingRefreshIsUnauthorizedAndGetIsNotOpen() throws Exception {
        mockMvc.perform(post("/api/v1/auth/refresh"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4105));
        mockMvc.perform(get("/api/v1/auth/refresh"))
                .andExpect(status().isMethodNotAllowed());
    }

    private MvcResult login() throws Exception {
        return mockMvc.perform(post("/api/v1/auth/login")
                        .contentType("application/json")
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(EMAIL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(header().string("Authorization", startsWith("Bearer ")))
                .andExpect(jsonPath("$.email").value(EMAIL))
                .andExpect(jsonPath("$.userId").value(member.getMemberUuid().toString()))
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andReturn();
    }

    private static String refreshHeader(MvcResult result) {
        String value = result.getResponse().getHeader(RefreshTokenHeader.NAME);
        assertThat(value).isNotBlank();
        return value;
    }
}
