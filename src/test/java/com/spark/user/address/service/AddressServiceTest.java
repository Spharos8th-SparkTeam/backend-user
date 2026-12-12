package com.spark.user.address.service;

import com.spark.user.address.dto.request.AddressCreateRequestDto;
import com.spark.user.address.dto.request.AddressUpdateRequestDto;
import com.spark.user.address.dto.response.AddressResponseDto;
import com.spark.user.address.entity.ShippingAddress;
import com.spark.user.address.repository.ShippingAddressRepository;
import com.spark.user.auth.CurrentMember;
import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
import com.spark.user.member.entity.Member;
import com.spark.user.member.repository.MemberRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AddressServiceTest {

    private final ShippingAddressRepository addressRepository = mock(ShippingAddressRepository.class);
    private final MemberRepository memberRepository = mock(MemberRepository.class);
    private AddressService addressService;
    private Member member;

    @BeforeEach
    void setUp() {
        addressService = new AddressService(
                new CurrentMember(),
                providerOf(addressRepository),
                providerOf(memberRepository));
        member = Member.createForSignup("user@example.com", "respark", "ko");
        authenticate(member.getMemberUuid());
        when(memberRepository.findByMemberUuid(member.getMemberUuid())).thenReturn(Optional.of(member));
        when(memberRepository.findByMemberUuidForUpdate(member.getMemberUuid())).thenReturn(Optional.of(member));
        when(addressRepository.saveAndFlush(any(ShippingAddress.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(addressRepository.saveAllAndFlush(anyList()))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void createStoresAddressForExistingMember() {
        when(addressRepository.findByMemberUuidAndDefaultAddressTrueAndDeletedAtIsNull(member.getMemberUuid()))
                .thenReturn(List.of());

        AddressResponseDto response = addressService.createAddress(
                member.getMemberUuid(),
                new AddressCreateRequestDto(
                        "Alex Kim",
                        "+1 512 555 0100",
                        "123 Main St",
                        "Apt 4",
                        "Austin",
                        "TX",
                        "78701",
                        "us",
                        true));

        assertThat(response.getUserId()).isEqualTo(member.getMemberUuid());
        assertThat(response.getAddressId()).isNotNull();
        assertThat(response.getRecipientName()).isEqualTo("Alex Kim");
        assertThat(response.getPhoneNumber()).isEqualTo("+1 512 555 0100");
        assertThat(response.getAddressLine()).isEqualTo("123 Main St");
        assertThat(response.getAddressDetail()).isEqualTo("Apt 4");
        assertThat(response.getCity()).isEqualTo("Austin");
        assertThat(response.getAdminArea()).isEqualTo("TX");
        assertThat(response.getPostcode()).isEqualTo("78701");
        assertThat(response.getCountry()).isEqualTo("US");
        assertThat(response.getDefaultAddress()).isTrue();
        InOrder order = inOrder(memberRepository, addressRepository);
        order.verify(memberRepository).findByMemberUuidForUpdate(member.getMemberUuid());
        order.verify(addressRepository)
                .findByMemberUuidAndDefaultAddressTrueAndDeletedAtIsNull(member.getMemberUuid());
        verify(memberRepository, never()).findByMemberUuid(any());
        verify(addressRepository).saveAndFlush(any(ShippingAddress.class));
    }

    @Test
    void createClearsPreviousDefaultWhenNewDefaultSaved() {
        ShippingAddress previous = ShippingAddress.create(
                member.getMemberUuid(),
                "이전",
                "010-1111-1111",
                "이전주소",
                "상세",
                "Austin",
                "TX",
                "11111",
                "US",
                true);
        when(addressRepository.findByMemberUuidAndDefaultAddressTrueAndDeletedAtIsNull(member.getMemberUuid()))
                .thenReturn(new ArrayList<>(List.of(previous)));

        addressService.createAddress(
                member.getMemberUuid(),
                new AddressCreateRequestDto(
                        "새수령", "010-2222-2222", "새주소", "2층", "Austin", "TX", "22222", "US", true));

        assertThat(previous.isDefaultAddress()).isFalse();
        verify(addressRepository).saveAllAndFlush(anyList());
    }

    @Test
    void getAddressesReturnsOnlyCallerMemberRows() {
        ShippingAddress own = ShippingAddress.create(
                member.getMemberUuid(),
                "홍길동",
                "010-0000-0000",
                "서울시",
                "1층",
                "서울",
                "서울특별시",
                "04524",
                "KR",
                true);
        when(addressRepository.findByMemberUuidAndDeletedAtIsNullOrderByCreatedAtDesc(member.getMemberUuid()))
                .thenReturn(List.of(own));

        List<AddressResponseDto> responses = addressService.getAddresses(member.getMemberUuid());

        assertThat(responses).hasSize(1);
        assertThat(responses.get(0).getUserId()).isEqualTo(member.getMemberUuid());
        assertThat(responses.get(0).getAddressId()).isEqualTo(own.getAddressUuid());
        verify(memberRepository).findByMemberUuid(member.getMemberUuid());
        verify(memberRepository, never()).findByMemberUuidForUpdate(any());
    }

    @Test
    void missingMemberUsesProposedNotFound() {
        UUID missing = UUID.fromString("11111111-1111-4111-8111-111111111111");
        authenticate(missing);
        when(memberRepository.findByMemberUuid(missing)).thenReturn(Optional.empty());
        when(memberRepository.findByMemberUuidForUpdate(missing)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> addressService.getAddresses(missing))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.MEMBER_NOT_FOUND);
        assertThatThrownBy(() -> addressService.createAddress(
                        missing,
                        new AddressCreateRequestDto("a", "b", "c", "d", "Austin", "TX", "e", "US", false)))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.MEMBER_NOT_FOUND);
        verify(addressRepository, never()).saveAndFlush(any());
        verify(addressRepository, never()).findByMemberUuidAndDeletedAtIsNullOrderByCreatedAtDesc(any());
        verify(addressRepository, never()).findByMemberUuidAndDefaultAddressTrueAndDeletedAtIsNull(any());
    }

    @Test
    void withdrawnMemberDoesNotReadAddresses() {
        member.withdraw(LocalDateTime.of(2026, 12, 8, 1, 0));
        UUID addressId = UUID.randomUUID();
        AddressCreateRequestDto createRequest = new AddressCreateRequestDto(
                "홍길동",
                "010-0000-0000",
                "서울시 중구 세종대로 110",
                "1층",
                "서울",
                "서울특별시",
                "04524",
                "KR",
                true);
        AddressUpdateRequestDto updateRequest =
                new AddressUpdateRequestDto("바꿈", null, null, null, null, null, null, null, true);

        assertThatThrownBy(() -> addressService.createAddress(member.getMemberUuid(), createRequest))
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.MEMBER_WITHDRAWN);
        assertThatThrownBy(() -> addressService.updateAddress(member.getMemberUuid(), addressId, updateRequest))
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.MEMBER_WITHDRAWN);
        assertThatThrownBy(() -> addressService.deleteAddress(member.getMemberUuid(), addressId))
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.MEMBER_WITHDRAWN);

        verify(memberRepository, never()).findByMemberUuid(any());
        verify(addressRepository, never()).findByAddressUuidAndDeletedAtIsNull(any());
        verify(addressRepository, never()).findByMemberUuidAndDefaultAddressTrueAndDeletedAtIsNull(any());
        verify(addressRepository, never()).saveAndFlush(any());
    }

    @Test
    void defaultAddressCannotBeDeleted() {
        ShippingAddress address = ShippingAddress.create(
                member.getMemberUuid(),
                "홍길동",
                "010-0000-0000",
                "서울시",
                "1층",
                "서울",
                "서울특별시",
                "04524",
                "KR",
                true);

        assertThatThrownBy(() -> address.markDeleted(LocalDateTime.now()))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.DEFAULT_ADDRESS_NOT_DELETABLE);
        assertThat(address.getDeletedAt()).isNull();
    }

    @Test
    void updateKeepsOmittedFieldsAndSwitchesDefault() {
        ShippingAddress previous = ShippingAddress.create(
                member.getMemberUuid(), "이전", "010-1111-1111", "이전주소", "상세", "Austin", "TX", "11111", "US", true);
        ShippingAddress target = ShippingAddress.create(
                member.getMemberUuid(), "대상", "010-2222-2222", "대상주소", "2층", "Austin", "TX", "22222", "US", false);
        when(addressRepository.findByAddressUuidAndDeletedAtIsNull(target.getAddressUuid()))
                .thenReturn(Optional.of(target));
        when(addressRepository.findByMemberUuidAndDefaultAddressTrueAndDeletedAtIsNull(member.getMemberUuid()))
                .thenReturn(new ArrayList<>(List.of(previous)));

        AddressResponseDto response = addressService.updateAddress(
                member.getMemberUuid(),
                target.getAddressUuid(),
                new AddressUpdateRequestDto("김수정", null, null, null, null, null, null, null, true));

        assertThat(response.getRecipientName()).isEqualTo("김수정");
        assertThat(response.getPhoneNumber()).isEqualTo("010-2222-2222");
        assertThat(response.getAddressLine()).isEqualTo("대상주소");
        assertThat(response.getAddressDetail()).isEqualTo("2층");
        assertThat(response.getCity()).isEqualTo("Austin");
        assertThat(response.getAdminArea()).isEqualTo("TX");
        assertThat(response.getPostcode()).isEqualTo("22222");
        assertThat(response.getCountry()).isEqualTo("US");
        assertThat(target.isDefaultAddress()).isTrue();
        assertThat(previous.isDefaultAddress()).isFalse();
        InOrder order = inOrder(memberRepository, addressRepository);
        order.verify(memberRepository).findByMemberUuidForUpdate(member.getMemberUuid());
        order.verify(addressRepository).findByAddressUuidAndDeletedAtIsNull(target.getAddressUuid());
        verify(memberRepository, never()).findByMemberUuid(any());
    }

    @Test
    void rejectedUpdateAndDeleteLeaveStoredAddressUntouched() {
        clearInvocations(addressRepository);
        ShippingAddress own = ShippingAddress.create(
                member.getMemberUuid(),
                "홍길동",
                "010-0000-0000",
                "서울시",
                "1층",
                "서울",
                "서울특별시",
                "04524",
                "KR",
                true);
        UUID otherMember = UUID.randomUUID();
        ShippingAddress foreign = ShippingAddress.create(
                otherMember, "타인", "010-9999-9999", "타인주소", "상세", "Austin", "TX", "99999", "US", false);
        when(addressRepository.findByAddressUuidAndDeletedAtIsNull(foreign.getAddressUuid()))
                .thenReturn(Optional.of(foreign));
        when(addressRepository.findByAddressUuidAndDeletedAtIsNull(own.getAddressUuid()))
                .thenReturn(Optional.of(own));

        assertThatThrownBy(() -> addressService.updateAddress(
                member.getMemberUuid(),
                foreign.getAddressUuid(),
                new AddressUpdateRequestDto("바꿈", null, null, null, null, null, null, null, true)))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.OTHER_MEMBER_PROFILE);
        assertThat(foreign.getRecipientName()).isEqualTo("타인");
        assertThat(foreign.isDefaultAddress()).isFalse();

        SecurityContextHolder.clearContext();
        assertThatThrownBy(() -> addressService.deleteAddress(member.getMemberUuid(), own.getAddressUuid()))
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.LOGIN_REQUIRED);
        assertThat(own.getDeletedAt()).isNull();
        assertThat(own.isDefaultAddress()).isTrue();

        authenticate(member.getMemberUuid());
        assertThatThrownBy(() -> addressService.deleteAddress(member.getMemberUuid(), own.getAddressUuid()))
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.DEFAULT_ADDRESS_NOT_DELETABLE);
        assertThat(own.getDeletedAt()).isNull();
        verify(addressRepository, never()).saveAndFlush(any());
    }

    @Test
    void createStoresNullDetailAndAcceptsKoreanRegion() {
        when(addressRepository.findByMemberUuidAndDefaultAddressTrueAndDeletedAtIsNull(member.getMemberUuid()))
                .thenReturn(List.of());

        AddressResponseDto omitted = addressService.createAddress(
                member.getMemberUuid(),
                new AddressCreateRequestDto(
                        "Alex Kim",
                        "+1 512 555 0100",
                        "123 Main St",
                        null,
                        "Austin",
                        "Texas",
                        "78701-1234",
                        "us",
                        false));
        AddressResponseDto blank = addressService.createAddress(
                member.getMemberUuid(),
                new AddressCreateRequestDto(
                        "김배송",
                        "010-0000-0001",
                        "서울시 중구 세종대로 110",
                        "   ",
                        "서울",
                        "서울특별시",
                        "04524",
                        "kr",
                        false));

        assertThat(omitted.getAddressDetail()).isNull();
        assertThat(omitted.getAdminArea()).isEqualTo("Texas");
        assertThat(omitted.getPostcode()).isEqualTo("78701-1234");
        assertThat(omitted.getCountry()).isEqualTo("US");
        assertThat(blank.getAddressDetail()).isNull();
        assertThat(blank.getCity()).isEqualTo("서울");
        assertThat(blank.getAdminArea()).isEqualTo("서울특별시");
        assertThat(blank.getCountry()).isEqualTo("KR");
    }

    @Test
    void updateClearsEmptyDetailAndRejectsBlankRegion() {
        ShippingAddress target = ShippingAddress.create(
                member.getMemberUuid(),
                "Alex Kim",
                "+1 512 555 0100",
                "123 Main St",
                "Apt 4",
                "Austin",
                "TX",
                "78701",
                "US",
                false);
        when(addressRepository.findByAddressUuidAndDeletedAtIsNull(target.getAddressUuid()))
                .thenReturn(Optional.of(target));

        AddressResponseDto cleared = addressService.updateAddress(
                member.getMemberUuid(),
                target.getAddressUuid(),
                new AddressUpdateRequestDto(null, null, null, "", null, null, null, null, null));

        assertThat(cleared.getAddressDetail()).isNull();
        assertThat(cleared.getCity()).isEqualTo("Austin");
        assertThat(cleared.getAdminArea()).isEqualTo("TX");
        assertThat(cleared.getPostcode()).isEqualTo("78701");
        assertThat(cleared.getCountry()).isEqualTo("US");
        assertThat(target.getAddressDetail()).isNull();

        assertBlankRegionRejected(target, " ", null, null, null);
        assertBlankRegionRejected(target, null, " ", null, null);
        assertBlankRegionRejected(target, null, null, " ", null);
        assertBlankRegionRejected(target, null, null, null, " ");
        assertThat(target.getCity()).isEqualTo("Austin");
        assertThat(target.getCountry()).isEqualTo("US");
    }

    private void assertBlankRegionRejected(
            ShippingAddress target,
            String city,
            String adminArea,
            String postcode,
            String country) {
        assertThatThrownBy(() -> addressService.updateAddress(
                member.getMemberUuid(),
                target.getAddressUuid(),
                new AddressUpdateRequestDto(null, null, null, null, city, adminArea, postcode, country, null)))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_INPUT_VALUE);
    }

    private static void authenticate(UUID memberUuid) {
        Jwt jwt = Jwt.withTokenValue("test-token")
                .header("alg", "none")
                .subject(memberUuid.toString())
                .build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }

    private static <T> ObjectProvider<T> providerOf(T value) {
        @SuppressWarnings("unchecked")
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(value);
        return provider;
    }
}
