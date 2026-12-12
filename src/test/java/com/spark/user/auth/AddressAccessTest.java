package com.spark.user.auth;

import com.jayway.jsonpath.JsonPath;
import com.spark.user.address.entity.ShippingAddress;
import com.spark.user.address.repository.ShippingAddressRepository;
import com.spark.user.member.entity.Member;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("standalone")
@Import(NonDatabaseTransactionConfig.class)
class AddressAccessTest {

    @DynamicPropertySource
    static void jwtProperties(DynamicPropertyRegistry registry) {
        LoginJwtTestSupport.registerConnected(registry);
    }

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ShippingAddressRepository addressRepository;

    @MockitoBean
    private MemberRepository memberRepository;

    private final List<ShippingAddress> rows = new ArrayList<>();
    private Member owner;
    private Member other;

    @BeforeEach
    void storeRowsInMemory() {
        rows.clear();
        owner = Member.createForSignup("address-owner@example.com", "owner", "ko");
        other = Member.createForSignup("address-other@example.com", "other", "ko");
        when(memberRepository.findByMemberUuid(any())).thenAnswer(invocation -> storedMember(invocation.getArgument(0)));
        when(memberRepository.findByMemberUuidForUpdate(any()))
                .thenAnswer(invocation -> storedMember(invocation.getArgument(0)));
        when(addressRepository.saveAndFlush(any(ShippingAddress.class))).thenAnswer(invocation -> {
            ShippingAddress address = invocation.getArgument(0);
            rows.removeIf(existing -> existing.getAddressUuid().equals(address.getAddressUuid()));
            rows.add(address);
            return address;
        });
        when(addressRepository.saveAllAndFlush(anyList())).thenAnswer(invocation -> invocation.getArgument(0));
        when(addressRepository.findByMemberUuidAndDeletedAtIsNullOrderByCreatedAtDesc(any()))
                .thenAnswer(invocation -> activeFor(invocation.getArgument(0)));
        when(addressRepository.findByMemberUuidAndDefaultAddressTrueAndDeletedAtIsNull(any()))
                .thenAnswer(invocation -> activeFor(invocation.getArgument(0)).stream()
                        .filter(ShippingAddress::isDefaultAddress)
                        .toList());
        when(addressRepository.findByAddressUuidAndDeletedAtIsNull(any())).thenAnswer(invocation -> rows.stream()
                .filter(address -> address.getAddressUuid().equals(invocation.getArgument(0)))
                .filter(address -> address.getDeletedAt() == null)
                .findFirst());
    }

    @Test
    void ownerCanUpdateAndReadBack() throws Exception {
        String firstId = createAddress(owner, "첫번째", true);
        String secondId = createAddress(owner, "두번째", false);

        mockMvc.perform(patch(item(owner, secondId))
                        .header("Authorization", LoginJwtTestSupport.bearer(owner.getMemberUuid()))
                        .contentType("application/json")
                        .content("""
                                {"recipientName":"김수정","defaultAddress":true}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.addressId").value(secondId))
                .andExpect(jsonPath("$.recipientName").value("김수정"))
                .andExpect(jsonPath("$.phoneNumber").value("010-0000-0000"))
                .andExpect(jsonPath("$.city").value("Austin"))
                .andExpect(jsonPath("$.adminArea").value("TX"))
                .andExpect(jsonPath("$.postcode").value("78701"))
                .andExpect(jsonPath("$.country").value("US"))
                .andExpect(jsonPath("$.defaultAddress").value(true));

        mockMvc.perform(get(list(owner))
                        .header("Authorization", LoginJwtTestSupport.bearer(owner.getMemberUuid())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
        ShippingAddress first = find(UUID.fromString(firstId));
        ShippingAddress second = find(UUID.fromString(secondId));
        assertThat(first.isDefaultAddress()).isFalse();
        assertThat(second.getRecipientName()).isEqualTo("김수정");
        assertThat(second.isDefaultAddress()).isTrue();
    }

    @Test
    void deleteDropsAddressFromList() throws Exception {
        createAddress(owner, "기본", true);
        String extraId = createAddress(owner, "추가", false);

        mockMvc.perform(delete(item(owner, extraId))
                        .header("Authorization", LoginJwtTestSupport.bearer(owner.getMemberUuid())))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        mockMvc.perform(get(list(owner))
                        .header("Authorization", LoginJwtTestSupport.bearer(owner.getMemberUuid())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].recipientName").value("기본"));
        assertThat(find(UUID.fromString(extraId)).getDeletedAt()).isNotNull();
    }

    @Test
    void rejectedCallsDoNotChangeAddressOrDefault() throws Exception {
        String addressId = createAddress(owner, "유지", true);
        String otherAddressId = createAddress(other, "타인주소", true);
        ShippingAddress own = find(UUID.fromString(addressId));
        ShippingAddress foreign = find(UUID.fromString(otherAddressId));

        mockMvc.perform(patch(item(owner, addressId))
                        .contentType("application/json")
                        .content("""
                                {"recipientName":"바꿈"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4103));
        mockMvc.perform(delete(item(owner, addressId)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4103));

        mockMvc.perform(patch(item(other, otherAddressId))
                        .header("Authorization", LoginJwtTestSupport.bearer(owner.getMemberUuid()))
                        .contentType("application/json")
                        .content("""
                                {"recipientName":"바꿈"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(4300));

        mockMvc.perform(patch(item(owner, otherAddressId))
                        .header("Authorization", LoginJwtTestSupport.bearer(owner.getMemberUuid()))
                        .contentType("application/json")
                        .content("""
                                {"recipientName":"바꿈","defaultAddress":true}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(4300));

        mockMvc.perform(delete(item(owner, addressId))
                        .header("Authorization", LoginJwtTestSupport.bearer(owner.getMemberUuid())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4014));

        assertThat(own.getRecipientName()).isEqualTo("유지");
        assertThat(own.isDefaultAddress()).isTrue();
        assertThat(own.getDeletedAt()).isNull();
        assertThat(foreign.getRecipientName()).isEqualTo("타인주소");
        assertThat(foreign.isDefaultAddress()).isTrue();
    }

    @Test
    void missingMemberReturnsProposedNotFound() throws Exception {
        UUID missing = UUID.randomUUID();
        String token = LoginJwtTestSupport.bearer(missing);

        mockMvc.perform(get("/api/v1/users/" + missing + "/address")
                        .header("Authorization", token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value(4200))
                .andExpect(jsonPath("$.message").value("회원 정보를 찾을 수 없습니다."));
        mockMvc.perform(post("/api/v1/users/" + missing + "/address")
                        .header("Authorization", token)
                        .contentType("application/json")
                        .content("""
                                {
                                  "recipientName": "없는회원",
                                  "phoneNumber": "010-0000-0000",
                                  "addressLine": "서울시",
                                  "addressDetail": "1층",
                                  "city": "서울",
                                  "adminArea": "서울특별시",
                                  "postcode": "04524",
                                  "country": "KR",
                                  "defaultAddress": true
                                }
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(4200));
    }

    @Test
    void blankRegionIsRejectedAndEmptyDetailClears() throws Exception {
        String created = mockMvc.perform(post(list(owner))
                        .header("Authorization", LoginJwtTestSupport.bearer(owner.getMemberUuid()))
                        .contentType("application/json")
                        .content("""
                                {
                                  "recipientName": "Alex Kim",
                                  "phoneNumber": "+1 512 555 0100",
                                  "addressLine": "123 Main St",
                                  "city": "Austin",
                                  "adminArea": "Texas",
                                  "postcode": "78701-1234",
                                  "country": "us",
                                  "defaultAddress": true
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.addressDetail").value(nullValue()))
                .andExpect(jsonPath("$.city").value("Austin"))
                .andExpect(jsonPath("$.adminArea").value("Texas"))
                .andExpect(jsonPath("$.postcode").value("78701-1234"))
                .andExpect(jsonPath("$.country").value("US"))
                .andReturn()
                .getResponse()
                .getContentAsString();
        String addressId = JsonPath.read(created, "$.addressId");
        assertThat(find(UUID.fromString(addressId)).getAddressDetail()).isNull();

        mockMvc.perform(patch(item(owner, addressId))
                        .header("Authorization", LoginJwtTestSupport.bearer(owner.getMemberUuid()))
                        .contentType("application/json")
                        .content("""
                                {"city":" "}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value(4000));
        assertThat(find(UUID.fromString(addressId)).getCity()).isEqualTo("Austin");

        mockMvc.perform(patch(item(owner, addressId))
                        .header("Authorization", LoginJwtTestSupport.bearer(owner.getMemberUuid()))
                        .contentType("application/json")
                        .content("""
                                {"adminArea":" ","country":" ","postcode":" "}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4000));
        ShippingAddress stored = find(UUID.fromString(addressId));
        assertThat(stored.getAdminArea()).isEqualTo("Texas");
        assertThat(stored.getCountry()).isEqualTo("US");
        assertThat(stored.getPostcode()).isEqualTo("78701-1234");

        mockMvc.perform(patch(item(owner, addressId))
                        .header("Authorization", LoginJwtTestSupport.bearer(owner.getMemberUuid()))
                        .contentType("application/json")
                        .content("""
                                {"addressDetail":""}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.addressDetail").value(nullValue()))
                .andExpect(jsonPath("$.city").value("Austin"))
                .andExpect(jsonPath("$.country").value("US"));
        assertThat(find(UUID.fromString(addressId)).getAddressDetail()).isNull();
    }

    private String createAddress(Member member, String recipientName, boolean defaultAddress) throws Exception {
        String body = mockMvc.perform(post(list(member))
                        .header("Authorization", LoginJwtTestSupport.bearer(member.getMemberUuid()))
                        .contentType("application/json")
                        .content("""
                                {
                                  "recipientName": "%s",
                                  "phoneNumber": "010-0000-0000",
                                  "addressLine": "123 Main St",
                                  "addressDetail": "Apt 4",
                                  "city": "Austin",
                                  "adminArea": "TX",
                                  "postcode": "78701",
                                  "country": "US",
                                  "defaultAddress": %s
                                }
                                """.formatted(recipientName, defaultAddress)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return JsonPath.read(body, "$.addressId");
    }

    private Optional<Member> storedMember(UUID memberUuid) {
        if (memberUuid.equals(owner.getMemberUuid())) {
            return Optional.of(owner);
        }
        if (memberUuid.equals(other.getMemberUuid())) {
            return Optional.of(other);
        }
        return Optional.empty();
    }

    private List<ShippingAddress> activeFor(UUID memberUuid) {
        return rows.stream()
                .filter(address -> address.getMemberUuid().equals(memberUuid))
                .filter(address -> address.getDeletedAt() == null)
                .toList();
    }

    private ShippingAddress find(UUID addressId) {
        return rows.stream()
                .filter(address -> address.getAddressUuid().equals(addressId))
                .findFirst()
                .orElseThrow();
    }

    private static String list(Member member) {
        return "/api/v1/users/" + member.getMemberUuid() + "/address";
    }

    private static String item(Member member, String addressId) {
        return list(member) + "/" + addressId;
    }
}
