package com.spark.user.auth;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("standalone")
class GoogleSocialAccessTest {

    @DynamicPropertySource
    static void googleClient(DynamicPropertyRegistry registry) {
        registry.add("user.google.client-id", () -> "test-client");
    }

    @Autowired
    private MockMvc mockMvc;

    @Test
    void invalidGoogleTokenIsNotASuccessfulLogin() throws Exception {
        mockMvc.perform(post("/api/v1/auth/social/login")
                        .contentType("application/json")
                        .content("""
                                {"provider":"GOOGLE","idToken":"not-a-jwt"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4107))
                .andExpect(header().doesNotExist("Authorization"));
    }
}
