package com.spark.user.auth;

import com.spark.user.address.dto.request.AddressCreateRequestDto;
import com.spark.user.address.dto.response.AddressResponseDto;
import com.spark.user.address.service.AddressService;
import com.spark.user.auth.dto.request.AuthPasswordUpdateRequestDto;
import com.spark.user.auth.service.AuthService;
import com.spark.user.user.dto.response.UserResponseDto;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("standalone")
class RequestDtoBindingTest {

    @DynamicPropertySource
    static void jwtProperties(DynamicPropertyRegistry registry) {
        LoginJwtTestSupport.registerConnected(registry);
    }

    private static final String TERMS_ID = "a1000001-0000-4000-8000-000000000001";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private AddressService addressService;

    @Test
    void nullAgreementElementIsRejectedBeforeSignup() throws Exception {
        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType("application/json")
                        .content(signupJson("[null]")))
                .andExpect(status().isBadRequest());

        verify(authService, never()).signup(any());
    }

    @Test
    void invalidAgreementFieldsAreRejectedBeforeSignup() throws Exception {
        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType("application/json")
                        .content(signupJson("[{\"termsId\":null,\"agreed\":true}]")))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType("application/json")
                        .content(signupJson("[{\"termsId\":\"" + TERMS_ID + "\",\"agreed\":null}]")))
                .andExpect(status().isBadRequest());

        verify(authService, never()).signup(any());
    }

    @Test
    void validAgreementReachesSignup() throws Exception {
        when(authService.signup(any())).thenReturn(UserResponseDto.builder()
                .userId(UUID.randomUUID())
                .email("user@example.com")
                .nickname("respark")
                .preferredLanguage("ko")
                .status("ACTIVE")
                .build());

        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType("application/json")
                        .content(signupJson("[{\"termsId\":\"" + TERMS_ID + "\",\"agreed\":true}]")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value("user@example.com"));

        verify(authService).signup(any());
    }

    @Test
    void addressJsonBindsExistingFieldsAndRejectsMissingRequiredValue() throws Exception {
        UUID userId = UUID.randomUUID();
        String authorization = LoginJwtTestSupport.bearer(userId);
        when(addressService.createAddress(eq(userId), any(AddressCreateRequestDto.class)))
                .thenAnswer(invocation -> {
                    AddressCreateRequestDto request = invocation.getArgument(1);
                    return AddressResponseDto.builder()
                            .addressId(UUID.randomUUID())
                            .userId(userId)
                            .recipientName(request.getRecipientName())
                            .phoneNumber(request.getPhoneNumber())
                            .addressLine(request.getAddressLine())
                            .addressDetail(request.getAddressDetail())
                            .city(request.getCity())
                            .adminArea(request.getAdminArea())
                            .postcode(request.getPostcode())
                            .country(request.getCountry())
                            .defaultAddress(request.getDefaultAddress())
                            .build();
                });

        mockMvc.perform(post("/api/v1/users/" + userId + "/address")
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
                                  "country": "kr",
                                  "defaultAddress": true
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.recipientName").value("김수신"))
                .andExpect(jsonPath("$.phoneNumber").value("01012345678"))
                .andExpect(jsonPath("$.addressLine").value("서울시 강남구"))
                .andExpect(jsonPath("$.addressDetail").value("101호"))
                .andExpect(jsonPath("$.city").value("서울"))
                .andExpect(jsonPath("$.adminArea").value("서울특별시"))
                .andExpect(jsonPath("$.postcode").value("06234"))
                .andExpect(jsonPath("$.country").value("kr"))
                .andExpect(jsonPath("$.defaultAddress").value(true));

        mockMvc.perform(post("/api/v1/users/" + userId + "/address")
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content("""
                                {
                                  "phoneNumber": "01012345678",
                                  "addressLine": "서울시 강남구",
                                  "addressDetail": "101호",
                                  "postcode": "06234",
                                  "defaultAddress": true
                                }
                                """))
                .andExpect(status().isBadRequest());
        verify(addressService).createAddress(eq(userId), any(AddressCreateRequestDto.class));
    }

    @Test
    void passwordUpdateJsonBindsWriteOnlyFieldsAndRejectsMissingPassword() throws Exception {
        String authorization = LoginJwtTestSupport.bearer(UUID.randomUUID());
        mockMvc.perform(patch("/api/v1/auth/password")
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content("""
                                {
                                  "currentPassword": "OldPassword1!",
                                  "password": "NewPassword1!",
                                  "verificationToken": "example-verification-token"
                                }
                                """))
                .andExpect(status().isNoContent());

        var captor = org.mockito.ArgumentCaptor.forClass(AuthPasswordUpdateRequestDto.class);
        verify(authService).updatePassword(captor.capture());
        AuthPasswordUpdateRequestDto request = captor.getValue();
        assertThat(request.getCurrentPassword()).isEqualTo("OldPassword1!");
        assertThat(request.getPassword()).isEqualTo("NewPassword1!");
        assertThat(request.getVerificationToken()).isEqualTo("example-verification-token");

        String serialized = jsonMapper.writeValueAsString(request);
        assertThat(serialized).doesNotContain("currentPassword");
        assertThat(serialized).doesNotContain("password");
        assertThat(serialized).doesNotContain("verificationToken");
        assertThat(serialized).doesNotContain("OldPassword1!");
        assertThat(serialized).doesNotContain("NewPassword1!");
        assertThat(serialized).doesNotContain("example-verification-token");

        mockMvc.perform(patch("/api/v1/auth/password")
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content("""
                                {"currentPassword":"OldPassword1!"}
                                """))
                .andExpect(status().isBadRequest());
        verify(authService).updatePassword(any());
    }

    @Test
    void addressRequestHasNoSetter() {
        assertThat(AddressCreateRequestDto.class.getMethods())
                .noneMatch(method -> method.getName().startsWith("set"));
        assertThat(AuthPasswordUpdateRequestDto.class.getMethods())
                .noneMatch(method -> method.getName().startsWith("set"));
    }

    private static String signupJson(String agreements) {
        return """
                {
                  "email": "user@example.com",
                  "verificationToken": "example-verification-token",
                  "password": "Password123!",
                  "preferredLanguage": "ko",
                  "agreements": %s
                }
                """.formatted(agreements);
    }
}
