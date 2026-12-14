package com.spark.user.auth;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.spark.user.address.entity.ShippingAddress;
import com.spark.user.address.repository.ShippingAddressRepository;
import com.spark.user.common.crypto.BCryptOneWayHasher;
import com.spark.user.member.entity.Member;
import com.spark.user.member.entity.MemberCredential;
import com.spark.user.member.repository.MemberCredentialRepository;
import com.spark.user.member.repository.MemberRepository;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.lang.reflect.Field;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("standalone")
@Import(NonDatabaseTransactionConfig.class)
class EmailLoginAccessTest {

    @DynamicPropertySource
    static void jwtProperties(DynamicPropertyRegistry registry) {
        LoginJwtTestSupport.registerConnected(registry);
    }

    private static final String EMAIL = "login-access@example.com";
    private static final String PASSWORD = "Password123!";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private MemberRepository memberRepository;

    @MockitoBean
    private MemberCredentialRepository credentialRepository;

    @MockitoBean
    private ShippingAddressRepository shippingAddressRepository;

    private Member member;

    @BeforeEach
    void storeMatchingCredential() {
        member = Member.createForSignup(EMAIL, "respark", "ko");
        String passwordHash = new BCryptOneWayHasher().hash(PASSWORD);
        lenient().when(memberRepository.findByEmail(EMAIL)).thenReturn(Optional.of(member));
        lenient().when(memberRepository.findByMemberUuid(member.getMemberUuid())).thenReturn(Optional.of(member));
        lenient().when(memberRepository.findByMemberUuidForUpdate(member.getMemberUuid()))
                .thenReturn(Optional.of(member));
        MemberCredential credential = MemberCredential.create(member.getMemberUuid(), passwordHash);
        lenient().when(credentialRepository.findById(member.getMemberUuid()))
                .thenReturn(Optional.of(credential));
        lenient().when(credentialRepository.findByMemberUuidForUpdate(member.getMemberUuid()))
                .thenReturn(Optional.of(credential));
        ShippingAddress address = ShippingAddress.create(
                member.getMemberUuid(),
                "홍길동",
                "010-0000-0000",
                "서울시 중구 세종대로 110",
                "1층",
                "서울",
                "서울특별시",
                "04524",
                "KR",
                true);
        lenient().when(shippingAddressRepository
                        .findByMemberUuidAndDeletedAtIsNullOrderByCreatedAtDesc(any()))
                .thenReturn(List.of(address));
    }

    @Test
    void loginIssuesCredentialForOwnProfileOnly() throws Exception {
        MvcResult login = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType("application/json")
                        .content(loginJson(EMAIL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(member.getMemberUuid().toString()))
                .andExpect(jsonPath("$.email").value(EMAIL))
                .andExpect(jsonPath("$.nickname").value("respark"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.accessToken").doesNotExist())
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(header().string("Authorization", startsWith("Bearer ")))
                .andExpect(header().doesNotExist("Set-Cookie"))
                .andExpect(header().doesNotExist("X-Test-Access-Token"))
                .andReturn();

        String authorization = LoginJwtTestSupport.authorization(login);
        String token = LoginJwtTestSupport.accessToken(authorization);
        assertThat(token).isNotBlank();
        assertThat(token.split("\\.")).hasSize(3);
        assertThat(LoginJwtTestSupport.algorithm(token)).isEqualTo("HS256");
        assertThat(login.getResponse().getContentAsString())
                .doesNotContain(token)
                .doesNotContain(PASSWORD);

        mockMvc.perform(get("/api/v1/users/" + member.getMemberUuid())
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(member.getMemberUuid().toString()))
                .andExpect(jsonPath("$.email").value(EMAIL))
                .andExpect(jsonPath("$.nickname").value("respark"))
                .andExpect(content().string(not(containsString(PASSWORD))))
                .andExpect(content().string(not(containsString(token))));

        mockMvc.perform(get("/api/v1/users/" + member.getMemberUuid()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value(4103))
                .andExpect(jsonPath("$.message").value("로그인이 필요합니다."));

        mockMvc.perform(get("/api/v1/users/" + member.getMemberUuid())
                        .header("Authorization", "Bearer " + LoginJwtTestSupport.expiredToken(member.getMemberUuid())))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value(4104))
                .andExpect(jsonPath("$.message").value("로그인이 만료되었습니다."));

        int signatureStart = token.lastIndexOf('.') + 1;
        char flipped = token.charAt(signatureStart) == 'a' ? 'b' : 'a';
        String tampered = token.substring(0, signatureStart) + flipped + token.substring(signatureStart + 1);
        mockMvc.perform(get("/api/v1/users/" + member.getMemberUuid())
                        .header("Authorization", "Bearer " + tampered))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4105));

        mockMvc.perform(get("/api/v1/users/" + UUID.randomUUID())
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value("다른 회원의 정보는 조회할 수 없습니다."))
                .andExpect(content().string(not(containsString(EMAIL))));
    }

    @Test
    void ownProfileHeadUsesSameChainAsGet() throws Exception {
        MvcResult login = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType("application/json")
                        .content(loginJson(EMAIL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(header().string("Authorization", startsWith("Bearer ")))
                .andReturn();
        String authorization = LoginJwtTestSupport.authorization(login);
        String userId = member.getMemberUuid().toString();

        mockMvc.perform(get("/api/v1/users/" + userId)
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(userId));
        mockMvc.perform(head("/api/v1/users/" + userId)
                        .header("Authorization", authorization))
                .andExpect(status().isOk());
        mockMvc.perform(head("/api/v1/users/" + userId))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value(4103))
                .andExpect(jsonPath("$.message").value("로그인이 필요합니다."));

        assertThatThrownBy(() -> mockMvc.perform(head("/api/v1/terms")).andReturn())
                .isInstanceOf(ServletException.class)
                .cause()
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("약관 저장소가 없습니다. local 또는 dev 프로필이 필요합니다.");
        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsWrongKeyAndRs256Tokens() throws Exception {
        mockMvc.perform(get("/api/v1/users/" + member.getMemberUuid())
                        .header("Authorization", LoginJwtTestSupport.bearerWithOtherSecret(member.getMemberUuid())))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value(4105));
        mockMvc.perform(get("/api/v1/users/" + member.getMemberUuid())
                        .header("Authorization", LoginJwtTestSupport.rs256Bearer(member.getMemberUuid())))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value(4105));
        mockMvc.perform(get("/api/v1/users/" + member.getMemberUuid() + "/address")
                        .header("Authorization", LoginJwtTestSupport.rs256Bearer(member.getMemberUuid())))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4105));
    }

    @Test
    void wrongPasswordDoesNotIssueCredential() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType("application/json")
                        .content(loginJson(EMAIL, "wrong-password")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value(4100))
                .andExpect(jsonPath("$.message").value("이메일 또는 비밀번호가 올바르지 않습니다."))
                .andExpect(header().doesNotExist("Authorization"))
                .andExpect(content().string(not(containsString("wrong-password"))));
    }

    @Test
    void protectedResourcesRequireOwnerAndDoNotOpenAdmin() throws Exception {
        MvcResult login = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType("application/json")
                        .content(loginJson(EMAIL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(header().string("Authorization", startsWith("Bearer ")))
                .andReturn();
        String authorization = LoginJwtTestSupport.authorization(login);
        String userId = member.getMemberUuid().toString();
        String otherUserId = UUID.randomUUID().toString();

        mockMvc.perform(patch("/api/v1/users/" + userId).contentType("application/json").content(profileJson()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4103));
        mockMvc.perform(delete("/api/v1/users/" + userId))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4103));
        mockMvc.perform(get("/api/v1/users/" + userId + "/address"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4103));
        mockMvc.perform(post("/api/v1/users/" + userId + "/address")
                        .contentType("application/json")
                        .content(addressJson()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4103));
        mockMvc.perform(get("/api/v1/users/" + userId + "/account"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4103));
        mockMvc.perform(post("/api/v1/users/" + userId + "/account")
                        .contentType("application/json")
                        .content(accountJson()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4103));
        mockMvc.perform(get("/api/v1/admin/" + userId))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4103));
        mockMvc.perform(post("/api/v1/auth/password/reset")
                        .contentType("application/json")
                        .content("""
                                {"email":"%s","password":"NewPassword1!"}
                                """.formatted(EMAIL)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4004));
        mockMvc.perform(patch("/api/v1/auth/password")
                        .contentType("application/json")
                        .content("""
                                {"currentPassword":"%s","password":"NewPassword1!"}
                                """.formatted(PASSWORD)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4103));
        mockMvc.perform(post("/api/v1/auth/social/login")
                        .contentType("application/json")
                        .content("""
                                {"provider":"GOOGLE","providerUserId":"social-user"}
                                """))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/auth/social/signup")
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(patch("/api/v1/users/" + otherUserId)
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content(profileJson()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(4300));
        mockMvc.perform(delete("/api/v1/users/" + otherUserId).header("Authorization", authorization))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(4300));
        mockMvc.perform(get("/api/v1/users/" + otherUserId + "/address").header("Authorization", authorization))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(4300));
        mockMvc.perform(post("/api/v1/users/" + otherUserId + "/address")
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content(addressJson()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(4300));
        mockMvc.perform(get("/api/v1/users/" + otherUserId + "/account").header("Authorization", authorization))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(4300));
        mockMvc.perform(post("/api/v1/users/" + otherUserId + "/account")
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content(accountJson()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(4300))
                .andExpect(content().string(not(containsString("110123456789"))));

        mockMvc.perform(patch("/api/v1/users/" + userId)
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content(profileJson()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("changed"));
        mockMvc.perform(get("/api/v1/users/" + userId).header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("changed"));
        mockMvc.perform(delete("/api/v1/users/" + userId).header("Authorization", authorization))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4004));
        mockMvc.perform(get("/api/v1/users/" + userId).header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));
        mockMvc.perform(get("/api/v1/users/" + userId + "/address").header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].userId").value(userId));
        mockMvc.perform(get("/api/v1/users/" + userId + "/account")
                        .header("Authorization", authorization))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value(4018))
                .andExpect(jsonPath("$.accountId").doesNotExist());
        mockMvc.perform(post("/api/v1/users/" + userId + "/account")
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content(accountJson()))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.status").value(410))
                .andExpect(jsonPath("$.code").value(4018))
                .andExpect(jsonPath("$.accountId").doesNotExist())
                .andExpect(content().string(not(containsString("110123456789"))));

        mockMvc.perform(get("/api/v1/admin/" + userId).header("Authorization", authorization))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.code").value(4301))
                .andExpect(jsonPath("$.message").value("관리자 권한을 확인할 수 없습니다."))
                .andExpect(content().string(not(containsString(EMAIL))));
        mockMvc.perform(get("/api/v1/admin/" + userId)
                        .header("Authorization", LoginJwtTestSupport.bearerWithRoleClaim(member.getMemberUuid())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(4301));

        mockMvc.perform(post("/api/v1/auth/password/reset")
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content("""
                                {"email":"%s","password":"NewPassword1!"}
                                """.formatted(EMAIL)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4004));
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType("application/json")
                        .content(loginJson(EMAIL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(header().string("Authorization", startsWith("Bearer ")));
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType("application/json")
                        .content(loginJson(EMAIL, "NewPassword1!")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4100))
                .andExpect(header().doesNotExist("Authorization"));

        mockMvc.perform(post("/api/v1/email/verifications")
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/auth/logout"))
                .andExpect(status().isNoContent());
    }

    @Test
    void openApiDoesNotPublishTestKeyOrDeliveryHeader() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("bearerAuth")))
                .andExpect(content().string(matchesPattern("(?s).*\"scheme\"\\s*:\\s*\"bearer\".*")))
                .andExpect(content().string(not(containsString("BEGIN PRIVATE KEY"))))
                .andExpect(content().string(not(containsString("X-Test-Access-Token"))));

        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/auth/logout"))
                .andExpect(status().isNoContent());
    }

    @Test
    void publicProfileIsOpenAndOwnProfileStaysProtected() throws Exception {
        String userId = member.getMemberUuid().toString();
        MvcResult open = mockMvc.perform(get("/api/v1/users/" + userId + "/public-profile"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(userId))
                .andExpect(jsonPath("$.nickname").value("respark"))
                .andExpect(jsonPath("$.profileImageKey").value(nullValue()))
                .andExpect(jsonPath("$.email").doesNotExist())
                .andExpect(jsonPath("$.preferredLanguage").doesNotExist())
                .andExpect(jsonPath("$.status").doesNotExist())
                .andExpect(jsonPath("$.emailVerifiedAt").doesNotExist())
                .andReturn();
        Map<String, Object> body = new ObjectMapper().readValue(
                open.getResponse().getContentAsString(),
                new TypeReference<Map<String, Object>>() {
                });
        assertThat(body.keySet()).containsExactlyInAnyOrder("userId", "nickname", "profileImageKey");

        member.updateProfile(null, "profiles/respark.png", null);
        mockMvc.perform(get("/api/v1/users/" + userId + "/public-profile"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profileImageKey").value("profiles/respark.png"))
                .andExpect(jsonPath("$.email").doesNotExist());

        mockMvc.perform(get("/api/v1/users/" + userId))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value(4103));

        MvcResult login = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType("application/json")
                        .content(loginJson(EMAIL, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn();
        String token = LoginJwtTestSupport.accessToken(LoginJwtTestSupport.authorization(login));
        mockMvc.perform(get("/api/v1/users/" + UUID.randomUUID())
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.code").value(4300));

        MvcResult missing = hiddenPublicProfile(UUID.randomUUID());
        Member suspended = Member.createForSignup("suspended-public@example.com", "stopped", "ko");
        replaceStatus(suspended, "SUSPENDED");
        lenient().when(memberRepository.findByMemberUuid(suspended.getMemberUuid()))
                .thenReturn(Optional.of(suspended));
        Member withdrawn = Member.createForSignup("withdrawn-public@example.com", "left", "ko");
        withdrawn.withdraw(LocalDateTime.of(2026, 12, 8, 0, 0));
        lenient().when(memberRepository.findByMemberUuid(withdrawn.getMemberUuid()))
                .thenReturn(Optional.of(withdrawn));
        assertSameNotFound(missing, hiddenPublicProfile(suspended.getMemberUuid()));
        assertSameNotFound(missing, hiddenPublicProfile(withdrawn.getMemberUuid()));

        MvcResult docs = mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andReturn();
        JsonNode paths = new ObjectMapper().readTree(docs.getResponse().getContentAsString()).path("paths");
        JsonNode publicSecurity = paths.path("/api/v1/users/{userId}/public-profile").path("get").path("security");
        assertThat(publicSecurity.isMissingNode() || publicSecurity.isEmpty()).isTrue();
        assertThat(paths.path("/api/v1/users/{userId}").path("get").path("security").toString()).contains("bearerAuth");
        assertThat(paths.path("/api/v1/users/{userId}").path("patch").path("security").toString()).contains("bearerAuth");
        assertThat(paths.path("/api/v1/users/{userId}").path("delete").path("security").toString()).contains("bearerAuth");
    }

    private MvcResult hiddenPublicProfile(UUID userId) throws Exception {
        return mockMvc.perform(get("/api/v1/users/" + userId + "/public-profile"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value(4200))
                .andExpect(jsonPath("$.message").value("회원 정보를 찾을 수 없습니다."))
                .andReturn();
    }

    private static void assertSameNotFound(MvcResult left, MvcResult right) throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        JsonNode leftBody = mapper.readTree(left.getResponse().getContentAsString());
        JsonNode rightBody = mapper.readTree(right.getResponse().getContentAsString());
        assertThat(right.getResponse().getStatus()).isEqualTo(left.getResponse().getStatus());
        assertThat(rightBody.path("status").asInt()).isEqualTo(leftBody.path("status").asInt());
        assertThat(rightBody.path("code").asInt()).isEqualTo(leftBody.path("code").asInt());
        assertThat(rightBody.path("message").asText()).isEqualTo(leftBody.path("message").asText());
    }

    private static void replaceStatus(Member member, String status) throws Exception {
        Field field = Member.class.getDeclaredField("status");
        field.setAccessible(true);
        field.set(member, status);
    }

    private static String loginJson(String email, String password) {
        return """
                {"email":"%s","password":"%s"}
                """.formatted(email, password);
    }

    private static String profileJson() {
        return """
                {"nickname":"changed","preferredLanguage":"ko"}
                """;
    }

    private static String addressJson() {
        return """
                {
                  "recipientName": "김수신",
                  "phoneNumber": "01012345678",
                  "addressLine": "서울시 강남구",
                  "addressDetail": "101호",
                  "city": "서울",
                  "adminArea": "서울특별시",
                  "postcode": "06234",
                  "country": "KR",
                  "defaultAddress": true
                }
                """;
    }

    private static String accountJson() {
        return """
                {
                  "holderName": "김예금",
                  "bankName": "예시은행",
                  "bankCode": "000",
                  "accountNumber": "110123456789",
                  "defaultAccount": true
                }
                """;
    }
}
