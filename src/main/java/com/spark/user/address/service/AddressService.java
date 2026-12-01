package com.spark.user.address.service;

import com.spark.user.address.dto.request.AddressCreateRequestDto;
import com.spark.user.address.dto.response.AddressResponseDto;
import com.spark.user.address.entity.ShippingAddress;
import com.spark.user.address.repository.ShippingAddressRepository;
import com.spark.user.member.repository.MemberRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class AddressService {

    private final ObjectProvider<ShippingAddressRepository> shippingAddressRepository;
    private final ObjectProvider<MemberRepository> memberRepository;

    public AddressService(
            ObjectProvider<ShippingAddressRepository> shippingAddressRepository,
            ObjectProvider<MemberRepository> memberRepository) {
        this.shippingAddressRepository = shippingAddressRepository;
        this.memberRepository = memberRepository;
    }

    @Transactional(readOnly = true)
    public List<AddressResponseDto> getAddresses(UUID userId) {
        requireMember(userId);
        return addresses().findByMemberUuidAndDeletedAtIsNullOrderByCreatedAtDesc(userId).stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional
    public AddressResponseDto createAddress(UUID userId, AddressCreateRequestDto request) {
        requireMember(userId);
        boolean makeDefault = Boolean.TRUE.equals(request.getDefaultAddress());
        if (makeDefault) {
            clearCurrentDefaults(userId);
        }
        ShippingAddress address = ShippingAddress.create(
                userId,
                request.getRecipientName(),
                request.getPhoneNumber(),
                request.getAddressLine(),
                request.getAddressDetail(),
                request.getPostcode(),
                makeDefault);
        addresses().saveAndFlush(address);
        return toResponse(address);
    }

    private void clearCurrentDefaults(UUID userId) {
        List<ShippingAddress> defaults =
                addresses().findByMemberUuidAndDefaultAddressTrueAndDeletedAtIsNull(userId);
        for (ShippingAddress current : defaults) {
            current.clearDefault();
        }
        if (!defaults.isEmpty()) {
            addresses().saveAllAndFlush(defaults);
        }
    }

    private void requireMember(UUID userId) {
        // 404 코드 대역이 없어, 없는 회원은 클라이언트 오류 번호를 만들지 않는다.
        if (members().findByMemberUuid(userId).isEmpty()) {
            throw new IllegalStateException("회원 원장을 찾을 수 없습니다.");
        }
    }

    private AddressResponseDto toResponse(ShippingAddress address) {
        return AddressResponseDto.builder()
                .addressId(address.getAddressUuid())
                .userId(address.getMemberUuid())
                .recipientName(address.getRecipientName())
                .phoneNumber(address.getPhoneNumber())
                .addressLine(address.getAddressLine())
                .addressDetail(address.getAddressDetail())
                .postcode(address.getPostcode())
                .defaultAddress(address.isDefaultAddress())
                .build();
    }

    private ShippingAddressRepository addresses() {
        ShippingAddressRepository repository = shippingAddressRepository.getIfAvailable();
        if (repository == null) {
            throw new IllegalStateException("배송지 저장소가 없습니다. local 또는 dev 프로필이 필요합니다.");
        }
        return repository;
    }

    private MemberRepository members() {
        MemberRepository repository = memberRepository.getIfAvailable();
        if (repository == null) {
            throw new IllegalStateException("회원 저장소가 없습니다. local 또는 dev 프로필이 필요합니다.");
        }
        return repository;
    }
}
