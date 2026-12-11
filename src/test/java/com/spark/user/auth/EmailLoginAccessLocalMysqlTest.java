package com.spark.user.auth;

import com.jayway.jsonpath.JsonPath;
import com.spark.user.common.crypto.OneWayHasher;
import com.spark.user.email.EmailSender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@Tag("local-mysql")
class EmailLoginAccessLocalMysqlTest {

    @DynamicPropertySource
    static void jwtProperties(DynamicPropertyRegistry registry) {
        LoginJwtTestSupport.registerConnected(registry);
    }

    private static final String SERVICE = "a1000001-0000-4000-8000-000000000001";
    private static final String PRIVACY = "a1000001-0000-4000-8000-000000000002";
    private static final String PAYMENT = "a1000001-0000-4000-8000-000000000003";
    private static final String PASSWORD = "Password123!";
    private static final String REQUIRED_AGREEMENTS = """
            [
              {"termsId":"%s","agreed":true},
              {"termsId":"%s","agreed":true},
              {"termsId":"%s","agreed":true}
            ]
            """.formatted(SERVICE, PRIVACY, PAYMENT);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private OneWayHasher oneWayHasher;

    @MockitoBean
    private EmailSender emailSender;

    private final AtomicReference<String> sentCode = new AtomicReference<>();
    private final List<String> emails = new ArrayList<>();

    @BeforeEach
    void captureSentCode() {
        sentCode.set(null);
        lenient().doAnswer(invocation -> {
            sentCode.set(invocation.getArgument(3));
            return null;
        }).when(emailSender).sendVerificationCode(any(), any(), any(), any());
    }

    @AfterEach
    void deleteFixtures() {
        for (String email : emails) {
            deleteEmail(email);
        }
        emails.clear();
    }

    @Test
    void loginWithStoredHashReadsOwnProfile() throws Exception {
        String email = signUp();
        String memberUuid = memberUuid(email);
        String passwordHash = jdbcTemplate.queryForObject(
                "SELECT password_hash FROM member_credential WHERE member_uuid = ?",
                String.class,
                memberUuid);
        assertThat(oneWayHasher.matches(PASSWORD, passwordHash)).isTrue();
        assertThat(passwordHash).doesNotContain(PASSWORD);

        MvcResult login = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType("application/json")
                        .content(loginJson(email, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(memberUuid))
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.accessToken").doesNotExist())
                .andExpect(header().string("Authorization", startsWith("Bearer ")))
                .andExpect(header().doesNotExist("Set-Cookie"))
                .andReturn();
        String authorization = LoginJwtTestSupport.authorization(login);
        String token = LoginJwtTestSupport.accessToken(authorization);
        assertThat(token).isNotBlank();
        assertThat(LoginJwtTestSupport.algorithm(token)).isEqualTo("HS256");
        assertThat(login.getResponse().getContentAsString())
                .doesNotContain(token)
                .doesNotContain(PASSWORD);

        mockMvc.perform(get("/api/v1/users/" + memberUuid)
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(memberUuid))
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(content().string(not(containsString(PASSWORD))));

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType("application/json")
                        .content(loginJson(email, "wrong-password")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4100))
                .andExpect(header().doesNotExist("Authorization"));

        jdbcTemplate.update("UPDATE member SET status = 'SUSPENDED' WHERE email = ?", email);
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType("application/json")
                        .content(loginJson(email, PASSWORD)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4101))
                .andExpect(header().doesNotExist("Authorization"));

        jdbcTemplate.update(
                "UPDATE member SET status = 'WITHDRAWN', withdrawn_at = CURRENT_TIMESTAMP(6) WHERE email = ?",
                email);
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType("application/json")
                        .content(loginJson(email, PASSWORD)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4102))
                .andExpect(header().doesNotExist("Authorization"));

        mockMvc.perform(get("/api/v1/terms"))
                .andExpect(status().isOk());
    }

    @Test
    void rejectsMissingExpiredAndOtherMemberAccess() throws Exception {
        String email = signUp();
        String memberUuid = memberUuid(email);
        MvcResult login = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType("application/json")
                        .content(loginJson(email, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn();
        String authorization = LoginJwtTestSupport.authorization(login);
        String token = LoginJwtTestSupport.accessToken(authorization);

        mockMvc.perform(get("/api/v1/users/" + memberUuid))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4103));

        mockMvc.perform(get("/api/v1/users/" + memberUuid)
                        .header("Authorization", "Bearer " + LoginJwtTestSupport.expiredToken(UUID.fromString(memberUuid))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4104));

        int signatureStart = token.lastIndexOf('.') + 1;
        char flipped = token.charAt(signatureStart) == 'a' ? 'b' : 'a';
        String tampered = token.substring(0, signatureStart) + flipped + token.substring(signatureStart + 1);
        mockMvc.perform(get("/api/v1/users/" + memberUuid)
                        .header("Authorization", "Bearer " + tampered))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4105));

        mockMvc.perform(get("/api/v1/users/" + UUID.randomUUID())
                        .header("Authorization", authorization))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(content().string(not(containsString(email))));
    }

    @Test
    void protectedResourcesRejectAnonymousOtherMembersAndAdmin() throws Exception {
        String email = signUp();
        String memberUuid = memberUuid(email);
        MvcResult login = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType("application/json")
                        .content(loginJson(email, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(header().string("Authorization", startsWith("Bearer ")))
                .andReturn();
        String authorization = LoginJwtTestSupport.authorization(login);
        String otherUserId = UUID.randomUUID().toString();

        mockMvc.perform(patch("/api/v1/users/" + memberUuid)
                        .contentType("application/json")
                        .content("""
                                {"nickname":"changed","preferredLanguage":"ko"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4103));
        mockMvc.perform(get("/api/v1/users/" + memberUuid + "/address"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4103));
        mockMvc.perform(get("/api/v1/users/" + memberUuid + "/account"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4103));
        mockMvc.perform(get("/api/v1/admin/" + memberUuid))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4103));

        mockMvc.perform(patch("/api/v1/users/" + otherUserId)
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content("""
                                {"nickname":"changed","preferredLanguage":"ko"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(4300));
        mockMvc.perform(delete("/api/v1/users/" + otherUserId).header("Authorization", authorization))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(4300));
        mockMvc.perform(post("/api/v1/users/" + otherUserId + "/address")
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content("""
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
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(4300));
        mockMvc.perform(get("/api/v1/admin/" + memberUuid).header("Authorization", authorization))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(4301))
                .andExpect(content().string(not(containsString(email))));

        mockMvc.perform(patch("/api/v1/users/" + memberUuid)
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content("""
                                {"nickname":"changed","preferredLanguage":"ko"}
                                """))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/users/" + memberUuid).header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("changed"));
        mockMvc.perform(get("/api/v1/terms"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    private String signUp() throws Exception {
        String email = "login-access-it-" + UUID.randomUUID() + "@example.com";
        emails.add(email);
        String nickname = "n" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        mockMvc.perform(post("/api/v1/email/verifications")
                        .contentType("application/json")
                        .content("""
                                {"email":"%s","purpose":"SIGNUP"}
                                """.formatted(email)))
                .andExpect(status().isCreated());
        String body = mockMvc.perform(post("/api/v1/email/verifications")
                        .contentType("application/json")
                        .content("""
                                {"email":"%s","purpose":"SIGNUP","verificationCode":"%s"}
                                """.formatted(email, sentCode.get())))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String verificationToken = JsonPath.read(body, "$.verificationToken");
        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType("application/json")
                        .content("""
                                {
                                  "email": "%s",
                                  "verificationToken": "%s",
                                  "nickname": "%s",
                                  "password": "%s",
                                  "preferredLanguage": "ko",
                                  "agreements": %s
                                }
                                """.formatted(email, verificationToken, nickname, PASSWORD, REQUIRED_AGREEMENTS)))
                .andExpect(status().isCreated());
        return email;
    }

    private static String loginJson(String email, String password) {
        return """
                {"email":"%s","password":"%s"}
                """.formatted(email, password);
    }

    private String memberUuid(String email) {
        return jdbcTemplate.queryForObject(
                "SELECT member_uuid FROM member WHERE email = ?",
                String.class,
                email);
    }

    private void deleteEmail(String email) {
        List<String> memberUuids = jdbcTemplate.queryForList(
                "SELECT member_uuid FROM member WHERE email = ?",
                String.class,
                email);
        for (String memberUuid : memberUuids) {
            jdbcTemplate.update("DELETE FROM member_terms_agreement WHERE member_uuid = ?", memberUuid);
            jdbcTemplate.update("DELETE FROM member_credential WHERE member_uuid = ?", memberUuid);
        }
        jdbcTemplate.update("DELETE FROM member WHERE email = ?", email);
        jdbcTemplate.update("DELETE FROM email_challenge WHERE email = ?", email);
        jdbcTemplate.update("DELETE FROM email_verification_limit WHERE email = ?", email);
    }
}
