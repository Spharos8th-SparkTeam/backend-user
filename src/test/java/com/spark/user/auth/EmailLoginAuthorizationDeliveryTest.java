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
class EmailLoginAuthorizationDeliveryTest {

    private static final String EMAIL = "login-authorization@example.com";
    private static final String PASSWORD = "Password123!";

    @DynamicPropertySource
    static void jwtProperties(DynamicPropertyRegistry registry) {
        LoginJwtTestSupport.registerIssuance(registry);
    }

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private MemberRepository memberRepository;

    @MockitoBean
    private MemberCredentialRepository credentialRepository;

    private Member member;

    @BeforeEach
    void storeMatchingCredential() {
        member = Member.createForSignup(EMAIL, "respark", "ko");
        String passwordHash = new BCryptOneWayHasher().hash(PASSWORD);
        lenient().when(memberRepository.findByEmail(EMAIL)).thenReturn(Optional.of(member));
        lenient().when(memberRepository.findByMemberUuid(member.getMemberUuid())).thenReturn(Optional.of(member));
        MemberCredential credential = MemberCredential.create(member.getMemberUuid(), passwordHash);
        lenient().when(credentialRepository.findById(member.getMemberUuid()))
                .thenReturn(Optional.of(credential));
        lenient().when(credentialRepository.findByMemberUuidForUpdate(member.getMemberUuid()))
                .thenReturn(Optional.of(credential));
    }

    @Test
    void loginResponseAuthorizationIsReusableBearer() throws Exception {
        MvcResult login = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType("application/json")
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(EMAIL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(member.getMemberUuid().toString()))
                .andExpect(jsonPath("$.accessToken").doesNotExist())
                .andExpect(header().string("Authorization", startsWith("Bearer ")))
                .andExpect(header().doesNotExist("X-Test-Access-Token"))
                .andReturn();

        String authorization = LoginJwtTestSupport.authorization(login);
        assertThat(login.getResponse().getContentAsString()).doesNotContain(LoginJwtTestSupport.accessToken(authorization));

        mockMvc.perform(get("/api/v1/users/" + member.getMemberUuid())
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(member.getMemberUuid().toString()));
    }
}
