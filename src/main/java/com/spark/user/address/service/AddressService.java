package com.spark.user.address.service;

import com.spark.user.address.dto.request.AddressCreateRequestDto;
import com.spark.user.address.dto.request.AddressUpdateRequestDto;
import com.spark.user.address.dto.response.AddressResponseDto;
import com.spark.user.address.entity.ShippingAddress;
import com.spark.user.address.repository.ShippingAddressRepository;
import com.spark.user.auth.CurrentMember;
import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
import com.spark.user.member.repository.MemberRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service
public class AddressService {

    private final CurrentMember currentMember;
    private final ObjectProvider<ShippingAddressRepository> shippingAddressRepository;
    private final ObjectProvider<MemberRepository> memberRepository;

    public AddressService(
            CurrentMember currentMember,
            ObjectProvider<ShippingAddressRepository> shippingAddressRepository,
            ObjectProvider<MemberRepository> memberRepository) {
        this.currentMember = currentMember;
        this.shippingAddressRepository = shippingAddressRepository;
        this.memberRepository = memberRepository;
    }

    @Transactional(readOnly = true)
    public List<AddressResponseDto> getAddresses(UUID userId) {
        currentMember.requireOwnUser(userId);
        requireMember(userId);
        return addresses().findByMemberUuidAndDeletedAtIsNullOrderByCreatedAtDesc(userId).stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional
    public AddressResponseDto createAddress(UUID userId, AddressCreateRequestDto request) {
        currentMember.requireOwnUser(userId);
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

    @Transactional
    public AddressResponseDto updateAddress(UUID userId, UUID addressId, AddressUpdateRequestDto request) {
        currentMember.requireOwnUser(userId);
        requireMember(userId);
        ShippingAddress address = requireOwnAddress(userId, addressId);
        if (Boolean.TRUE.equals(request.getDefaultAddress())) {
            clearCurrentDefaults(userId);
            address.markDefault();
        } else if (Boolean.FALSE.equals(request.getDefaultAddress()) && address.isDefaultAddress()) {
            throw new BusinessException(ErrorCode.DEFAULT_ADDRESS_REQUIRED);
        }
        address.change(
                request.getRecipientName(),
                request.getPhoneNumber(),
                request.getAddressLine(),
                request.getAddressDetail(),
                request.getPostcode());
        addresses().saveAndFlush(address);
        return toResponse(address);
    }

    @Transactional
    public void deleteAddress(UUID userId, UUID addressId) {
        currentMember.requireOwnUser(userId);
        requireMember(userId);
        ShippingAddress address = requireOwnAddress(userId, addressId);
        address.markDeleted(LocalDateTime.now());
        addresses().saveAndFlush(address);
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

    private ShippingAddress requireOwnAddress(UUID userId, UUID addressId) {
        // 404 코드 대역이 없어 없는 배송지는 기존 400을 쓴다. 다른 회원 소유는 임시 403을 재사용한다.
        ShippingAddress address = addresses().findByAddressUuidAndDeletedAtIsNull(addressId)
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_INPUT_VALUE));
        if (!userId.equals(address.getMemberUuid())) {
            throw new BusinessException(ErrorCode.OTHER_MEMBER_PROFILE);
        }
        return address;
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
