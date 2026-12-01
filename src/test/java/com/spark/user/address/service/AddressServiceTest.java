package com.spark.user.address.service;

import com.spark.user.address.dto.request.AddressCreateRequestDto;
import com.spark.user.address.dto.response.AddressResponseDto;
import com.spark.user.address.entity.ShippingAddress;
import com.spark.user.address.repository.ShippingAddressRepository;
import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
import com.spark.user.member.entity.Member;
import com.spark.user.member.repository.MemberRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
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
        addressService = new AddressService(providerOf(addressRepository), providerOf(memberRepository));
        member = Member.createForSignup("user@example.com", "respark", "ko");
        when(memberRepository.findByMemberUuid(member.getMemberUuid())).thenReturn(Optional.of(member));
        when(addressRepository.saveAndFlush(any(ShippingAddress.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(addressRepository.saveAllAndFlush(anyList()))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void createStoresAddressForExistingMember() {
        when(addressRepository.findByMemberUuidAndDefaultAddressTrueAndDeletedAtIsNull(member.getMemberUuid()))
                .thenReturn(List.of());

        AddressResponseDto response = addressService.createAddress(
                member.getMemberUuid(),
                new AddressCreateRequestDto(
                        "홍길동",
                        "010-0000-0000",
                        "서울시 중구 세종대로 110",
                        "1층",
                        "04524",
                        true));

        assertThat(response.getUserId()).isEqualTo(member.getMemberUuid());
        assertThat(response.getAddressId()).isNotNull();
        assertThat(response.getRecipientName()).isEqualTo("홍길동");
        assertThat(response.getDefaultAddress()).isTrue();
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
                "11111",
                true);
        when(addressRepository.findByMemberUuidAndDefaultAddressTrueAndDeletedAtIsNull(member.getMemberUuid()))
                .thenReturn(new ArrayList<>(List.of(previous)));

        addressService.createAddress(
                member.getMemberUuid(),
                new AddressCreateRequestDto("새수령", "010-2222-2222", "새주소", "2층", "22222", true));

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
                "04524",
                true);
        when(addressRepository.findByMemberUuidAndDeletedAtIsNullOrderByCreatedAtDesc(member.getMemberUuid()))
                .thenReturn(List.of(own));

        List<AddressResponseDto> responses = addressService.getAddresses(member.getMemberUuid());

        assertThat(responses).hasSize(1);
        assertThat(responses.get(0).getUserId()).isEqualTo(member.getMemberUuid());
        assertThat(responses.get(0).getAddressId()).isEqualTo(own.getAddressUuid());
    }

    @Test
    void missingMemberDoesNotInventClientErrorCode() {
        UUID missing = UUID.fromString("11111111-1111-4111-8111-111111111111");
        when(memberRepository.findByMemberUuid(missing)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> addressService.getAddresses(missing))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> addressService.createAddress(
                        missing,
                        new AddressCreateRequestDto("a", "b", "c", "d", "e", false)))
                .isInstanceOf(IllegalStateException.class);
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
                "04524",
                true);

        assertThatThrownBy(() -> address.markDeleted(LocalDateTime.now()))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.DEFAULT_ADDRESS_NOT_DELETABLE);
        assertThat(address.getDeletedAt()).isNull();
    }

    private static <T> ObjectProvider<T> providerOf(T value) {
        @SuppressWarnings("unchecked")
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(value);
        return provider;
    }
}
