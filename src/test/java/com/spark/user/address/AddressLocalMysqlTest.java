package com.spark.user.address;

import com.jayway.jsonpath.JsonPath;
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
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@Tag("local-mysql")
class AddressLocalMysqlTest {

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

    @AfterEach
    void deleteFixtures() {
        if (memberUuid != null) {
            jdbcTemplate.update("DELETE FROM shipping_address WHERE member_uuid = ?", memberUuid.toString());
            jdbcTemplate.update("DELETE FROM member WHERE member_uuid = ?", memberUuid.toString());
        }
        if (otherUuid != null) {
            jdbcTemplate.update("DELETE FROM shipping_address WHERE member_uuid = ?", otherUuid.toString());
            jdbcTemplate.update("DELETE FROM member WHERE member_uuid = ?", otherUuid.toString());
        }
        memberUuid = null;
        otherUuid = null;
    }

    @Test
    void createPersistsAndListReturnsOnlyOwnAddresses() throws Exception {
        memberUuid = insertMember("addrOwner1");
        otherUuid = insertMember("addrOther1");
        insertAddress(otherUuid, "타인", true);

        MvcResult created = mockMvc.perform(post("/api/v1/users/" + memberUuid + "/address")
                        .header("Authorization", LoginJwtTestSupport.bearer(memberUuid))
                        .contentType("application/json")
                        .content(addressJson("홍길동", true)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value(memberUuid.toString()))
                .andExpect(jsonPath("$.recipientName").value("홍길동"))
                .andExpect(jsonPath("$.defaultAddress").value(true))
                .andExpect(jsonPath("$.addressId").isNotEmpty())
                .andReturn();

        String addressId = JsonPath.read(created.getResponse().getContentAsString(), "$.addressId");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT recipient_name FROM shipping_address WHERE address_uuid = ?",
                String.class,
                addressId)).isEqualTo("홍길동");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT member_uuid FROM shipping_address WHERE address_uuid = ?",
                String.class,
                addressId)).isEqualTo(memberUuid.toString());

        mockMvc.perform(get("/api/v1/users/" + memberUuid + "/address")
                        .header("Authorization", LoginJwtTestSupport.bearer(memberUuid)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].addressId").value(addressId))
                .andExpect(jsonPath("$[0].userId").value(memberUuid.toString()))
                .andExpect(jsonPath("$[0].recipientName").value("홍길동"));
    }

    @Test
    void keepsSingleDefaultPerMember() throws Exception {
        memberUuid = insertMember("addrOwner2");

        mockMvc.perform(post("/api/v1/users/" + memberUuid + "/address")
                        .header("Authorization", LoginJwtTestSupport.bearer(memberUuid))
                        .contentType("application/json")
                        .content(addressJson("첫번째", true)))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/users/" + memberUuid + "/address")
                        .header("Authorization", LoginJwtTestSupport.bearer(memberUuid))
                        .contentType("application/json")
                        .content(addressJson("두번째", true)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.recipientName").value("두번째"))
                .andExpect(jsonPath("$.defaultAddress").value(true));

        List<Integer> defaults = jdbcTemplate.queryForList(
                """
                        SELECT is_default FROM shipping_address
                        WHERE member_uuid = ? AND deleted_at IS NULL
                        ORDER BY created_at
                        """,
                Integer.class,
                memberUuid.toString());
        assertThat(defaults).containsExactly(0, 1);

        Long defaultCount = jdbcTemplate.queryForObject(
                """
                        SELECT COUNT(*) FROM shipping_address
                        WHERE member_uuid = ? AND is_default = 1 AND deleted_at IS NULL
                        """,
                Long.class,
                memberUuid.toString());
        assertThat(defaultCount).isOne();

        mockMvc.perform(get("/api/v1/users/" + memberUuid + "/address")
                        .header("Authorization", LoginJwtTestSupport.bearer(memberUuid)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void updateDeleteAndRejectedCallsKeepStoredRows() throws Exception {
        memberUuid = insertMember("addrOwner3");
        otherUuid = insertMember("addrOther3");
        String ownerToken = LoginJwtTestSupport.bearer(memberUuid);
        String otherToken = LoginJwtTestSupport.bearer(otherUuid);

        String defaultId = createdAddressId(memberUuid, ownerToken, "기본", true);
        String extraId = createdAddressId(memberUuid, ownerToken, "추가", false);
        String foreignId = createdAddressId(otherUuid, otherToken, "타인", true);

        mockMvc.perform(patch("/api/v1/users/" + memberUuid + "/address/" + extraId)
                        .header("Authorization", ownerToken)
                        .contentType("application/json")
                        .content("""
                                {"recipientName":"수정됨","defaultAddress":true}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recipientName").value("수정됨"))
                .andExpect(jsonPath("$.defaultAddress").value(true));

        mockMvc.perform(get("/api/v1/users/" + memberUuid + "/address")
                        .header("Authorization", ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
        assertThat(column(extraId, "recipient_name")).isEqualTo("수정됨");
        assertThat(flag(column(extraId, "is_default"))).isTrue();
        assertThat(flag(column(defaultId, "is_default"))).isFalse();

        mockMvc.perform(patch("/api/v1/users/" + memberUuid + "/address/" + extraId)
                        .contentType("application/json")
                        .content("""
                                {"recipientName":"거절"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4103));
        mockMvc.perform(patch("/api/v1/users/" + otherUuid + "/address/" + foreignId)
                        .header("Authorization", ownerToken)
                        .contentType("application/json")
                        .content("""
                                {"recipientName":"거절"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(4300));
        mockMvc.perform(patch("/api/v1/users/" + memberUuid + "/address/" + foreignId)
                        .header("Authorization", ownerToken)
                        .contentType("application/json")
                        .content("""
                                {"recipientName":"거절","defaultAddress":true}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(4300));
        mockMvc.perform(delete("/api/v1/users/" + memberUuid + "/address/" + extraId)
                        .header("Authorization", ownerToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4014));

        assertThat(column(extraId, "recipient_name")).isEqualTo("수정됨");
        assertThat(flag(column(extraId, "is_default"))).isTrue();
        assertThat(column(extraId, "deleted_at")).isNull();
        assertThat(column(foreignId, "recipient_name")).isEqualTo("타인");
        assertThat(flag(column(foreignId, "is_default"))).isTrue();

        mockMvc.perform(delete("/api/v1/users/" + memberUuid + "/address/" + defaultId)
                        .header("Authorization", ownerToken))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/users/" + memberUuid + "/address")
                        .header("Authorization", ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].addressId").value(extraId));
        assertThat(column(defaultId, "deleted_at")).isNotNull();
    }

    @Test
    void missingMemberReturnsProposedNotFound() throws Exception {
        UUID missing = UUID.randomUUID();
        String token = LoginJwtTestSupport.bearer(missing);
        String addressId = UUID.randomUUID().toString();

        mockMvc.perform(get("/api/v1/users/" + missing + "/address")
                        .header("Authorization", token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value(4200))
                .andExpect(jsonPath("$.message").value("회원 정보를 찾을 수 없습니다."));
        mockMvc.perform(post("/api/v1/users/" + missing + "/address")
                        .header("Authorization", token)
                        .contentType("application/json")
                        .content(addressJson("없는회원", true)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(4200));
        mockMvc.perform(patch("/api/v1/users/" + missing + "/address/" + addressId)
                        .header("Authorization", token)
                        .contentType("application/json")
                        .content("""
                                {"recipientName":"없는회원"}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(4200));
        mockMvc.perform(delete("/api/v1/users/" + missing + "/address/" + addressId)
                        .header("Authorization", token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(4200));
    }

    @Test
    void directDefaultClearAndMissingAddressStayCurrentCodes() throws Exception {
        memberUuid = insertMember("addrOwner4");
        String token = LoginJwtTestSupport.bearer(memberUuid);
        String addressId = createdAddressId(memberUuid, token, "유지", true);
        String missingAddressId = UUID.randomUUID().toString();

        mockMvc.perform(patch("/api/v1/users/" + memberUuid + "/address/" + addressId)
                        .header("Authorization", token)
                        .contentType("application/json")
                        .content("""
                                {"defaultAddress":false}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4015));
        mockMvc.perform(patch("/api/v1/users/" + memberUuid + "/address/" + missingAddressId)
                        .header("Authorization", token)
                        .contentType("application/json")
                        .content("""
                                {"recipientName":"없는주소"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4000));
        mockMvc.perform(delete("/api/v1/users/" + memberUuid + "/address/" + missingAddressId)
                        .header("Authorization", token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4000));

        assertThat(column(addressId, "recipient_name")).isEqualTo("유지");
        assertThat(flag(column(addressId, "is_default"))).isTrue();
        assertThat(column(addressId, "deleted_at")).isNull();
    }

    private String createdAddressId(UUID userId, String authorization, String recipientName, boolean defaultAddress)
            throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/users/" + userId + "/address")
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content(addressJson(recipientName, defaultAddress)))
                .andExpect(status().isCreated())
                .andReturn();
        return JsonPath.read(created.getResponse().getContentAsString(), "$.addressId");
    }

    private static boolean flag(Object value) {
        if (value instanceof Boolean enabled) {
            return enabled;
        }
        if (value instanceof Number number) {
            return number.intValue() == 1;
        }
        return false;
    }

    private Object column(String addressId, String column) {
        return jdbcTemplate.queryForObject(
                "SELECT " + column + " FROM shipping_address WHERE address_uuid = ?",
                Object.class,
                addressId);
    }

    private UUID insertMember(String nickname) {
        UUID uuid = UUID.randomUUID();
        String email = "address-" + uuid.toString().substring(0, 8) + "@example.com";
        jdbcTemplate.update("""
                INSERT INTO member (
                  member_uuid, email, nickname, preferred_language, status, email_verified_at
                ) VALUES (?, ?, ?, 'ko', 'ACTIVE', CURRENT_TIMESTAMP(6))
                """,
                uuid.toString(),
                email,
                nickname);
        return uuid;
    }

    private void insertAddress(UUID owner, String recipientName, boolean defaultAddress) {
        jdbcTemplate.update("""
                INSERT INTO shipping_address (
                  address_uuid, member_uuid, recipient_name, phone_number,
                  address_line, address_detail, city, admin_area, postcode, country, is_default
                ) VALUES (?, ?, ?, '010-9999-9999', '타인주소', '상세', 'Austin', 'TX', '99999', 'US', ?)
                """,
                UUID.randomUUID().toString(),
                owner.toString(),
                recipientName,
                defaultAddress ? 1 : 0);
    }

    private static String addressJson(String recipientName, boolean defaultAddress) {
        return """
                {
                  "recipientName": "%s",
                  "phoneNumber": "010-0000-0000",
                  "addressLine": "서울시 중구 세종대로 110",
                  "addressDetail": "1층",
                  "city": "서울",
                  "adminArea": "서울특별시",
                  "postcode": "04524",
                  "country": "KR",
                  "defaultAddress": %s
                }
                """.formatted(recipientName, defaultAddress);
    }
}
