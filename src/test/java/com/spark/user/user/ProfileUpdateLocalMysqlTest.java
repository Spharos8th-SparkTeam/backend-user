package com.spark.user.user;

import com.spark.user.auth.LoginJwtTestSupport;
import org.junit.jupiter.api.AfterEach;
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
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@Tag("local-mysql")
class ProfileUpdateLocalMysqlTest {

    @DynamicPropertySource
    static void jwtProperties(DynamicPropertyRegistry registry) {
        LoginJwtTestSupport.registerConnected(registry);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID memberUuid;
    private UUID otherUuid;
    private String email;

    @AfterEach
    void deleteFixtures() {
        if (memberUuid != null) {
            jdbcTemplate.update("DELETE FROM member WHERE member_uuid = ?", memberUuid.toString());
        }
        if (otherUuid != null) {
            jdbcTemplate.update("DELETE FROM member WHERE member_uuid = ?", otherUuid.toString());
        }
        memberUuid = null;
        otherUuid = null;
        email = null;
    }

    @Test
    void patchPersistsSelectedFieldsAndGetReadsThem() throws Exception {
        memberUuid = insertMember("ko", "seednick01", null);

        mockMvc.perform(patch("/api/v1/users/" + memberUuid)
                        .header("Authorization", LoginJwtTestSupport.bearer(memberUuid))
                        .contentType("application/json")
                        .content("""
                                {
                                  "nickname": "respark_new",
                                  "profileImageKey": "profiles/example.png",
                                  "preferredLanguage": "en"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(memberUuid.toString()))
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.nickname").value("respark_new"))
                .andExpect(jsonPath("$.profileImageKey").value("profiles/example.png"))
                .andExpect(jsonPath("$.preferredLanguage").value("en"))
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        assertThat(jdbcTemplate.queryForObject(
                "SELECT nickname FROM member WHERE member_uuid = ?", String.class, memberUuid.toString()))
                .isEqualTo("respark_new");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT profile_image_key FROM member WHERE member_uuid = ?", String.class, memberUuid.toString()))
                .isEqualTo("profiles/example.png");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT preferred_language FROM member WHERE member_uuid = ?", String.class, memberUuid.toString()))
                .isEqualTo("en");

        mockMvc.perform(get("/api/v1/users/" + memberUuid)
                        .header("Authorization", LoginJwtTestSupport.bearer(memberUuid)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("respark_new"))
                .andExpect(jsonPath("$.profileImageKey").value("profiles/example.png"))
                .andExpect(jsonPath("$.preferredLanguage").value("en"))
                .andExpect(jsonPath("$.email").value(email));
    }

    @Test
    void patchKeepsOmittedFields() throws Exception {
        memberUuid = insertMember("ja", "keepnick01", "profiles/keep.png");

        mockMvc.perform(patch("/api/v1/users/" + memberUuid)
                        .header("Authorization", LoginJwtTestSupport.bearer(memberUuid))
                        .contentType("application/json")
                        .content("""
                                {
                                  "nickname": "keepnick02"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("keepnick02"))
                .andExpect(jsonPath("$.profileImageKey").value("profiles/keep.png"))
                .andExpect(jsonPath("$.preferredLanguage").value("ja"));

        assertThat(jdbcTemplate.queryForObject(
                "SELECT profile_image_key FROM member WHERE member_uuid = ?", String.class, memberUuid.toString()))
                .isEqualTo("profiles/keep.png");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT preferred_language FROM member WHERE member_uuid = ?", String.class, memberUuid.toString()))
                .isEqualTo("ja");
    }

    @Test
    void rejectsDuplicateNickname() throws Exception {
        memberUuid = insertMember("ko", "ownerNick1", null);
        otherUuid = insertMember("ko", "takenNick1", null);

        mockMvc.perform(patch("/api/v1/users/" + memberUuid)
                        .header("Authorization", LoginJwtTestSupport.bearer(memberUuid))
                        .contentType("application/json")
                        .content("""
                                {
                                  "nickname": "takenNick1"
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(4010));

        assertThat(jdbcTemplate.queryForObject(
                "SELECT nickname FROM member WHERE member_uuid = ?", String.class, memberUuid.toString()))
                .isEqualTo("ownerNick1");
    }

    @Test
    void rejectedPatchLeavesStoredProfile() throws Exception {
        memberUuid = insertMember("ko", "stayNick1", "profiles/stay.png");
        otherUuid = insertMember("en", "otherNick1", null);

        mockMvc.perform(patch("/api/v1/users/" + memberUuid)
                        .contentType("application/json")
                        .content("""
                                {"nickname":"changed"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4103));
        mockMvc.perform(get("/api/v1/users/" + memberUuid))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(patch("/api/v1/users/" + memberUuid)
                        .header("Authorization", LoginJwtTestSupport.bearer(otherUuid))
                        .contentType("application/json")
                        .content("""
                                {"nickname":"changed","preferredLanguage":"ja"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(4300));

        assertThat(jdbcTemplate.queryForObject(
                "SELECT nickname FROM member WHERE member_uuid = ?", String.class, memberUuid.toString()))
                .isEqualTo("stayNick1");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT preferred_language FROM member WHERE member_uuid = ?",
                String.class,
                memberUuid.toString()))
                .isEqualTo("ko");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT profile_image_key FROM member WHERE member_uuid = ?",
                String.class,
                memberUuid.toString()))
                .isEqualTo("profiles/stay.png");
    }

    private UUID insertMember(String language, String nickname, String profileImageKey) {
        UUID uuid = UUID.randomUUID();
        String memberEmail = "profile-" + uuid.toString().substring(0, 8) + "@example.com";
        jdbcTemplate.update("""
                INSERT INTO member (
                  member_uuid, email, nickname, profile_image_key, preferred_language, status, email_verified_at
                ) VALUES (?, ?, ?, ?, ?, 'ACTIVE', CURRENT_TIMESTAMP(6))
                """,
                uuid.toString(),
                memberEmail,
                nickname,
                profileImageKey,
                language);
        if (email == null) {
            email = memberEmail;
        }
        return uuid;
    }
}
