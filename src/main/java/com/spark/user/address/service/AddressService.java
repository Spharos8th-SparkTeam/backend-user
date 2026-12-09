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
        currentMember.requireOwnAuthenticatedUser(userId);
        lockOwnMember(userId);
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
                request.getCity(),
                request.getAdminArea(),
                request.getPostcode(),
                request.getCountry(),
                makeDefault);
        addresses().saveAndFlush(address);
        return toResponse(address);
    }

    @Transactional
    public AddressResponseDto updateAddress(UUID userId, UUID addressId, AddressUpdateRequestDto request) {
        currentMember.requireOwnAuthenticatedUser(userId);
        lockOwnMember(userId);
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
                request.getCity(),
                request.getAdminArea(),
                request.getPostcode(),
                request.getCountry());
        addresses().saveAndFlush(address);
        return toResponse(address);
    }

    @Transactional
    public void deleteAddress(UUID userId, UUID addressId) {
        currentMember.requireOwnAuthenticatedUser(userId);
        lockOwnMember(userId);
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

    // 배송지와 기본 배송지는 이 잠금 다음에 읽는다.
    // 잠금 없이 수정이 주소를 읽으면, 먼저 커밋된 삭제의 deleted_at을 다시 비울 수 있다.
    private void lockOwnMember(UUID userId) {
        Member member = members().findByMemberUuidForUpdate(userId).orElseThrow(AddressService::missingMember);
        if (member.isWithdrawn()) {
            throw new BusinessException(ErrorCode.MEMBER_WITHDRAWN);
        }
    }

    private void requireMember(UUID userId) {
        if (members().findByMemberUuid(userId).isEmpty()) {
            throw missingMember();
        }
    }

    // 토큰과 경로가 같아도 원장 행이 없으면 500이 아니다. 404/4200은 합의 전 제안이다.
    private static BusinessException missingMember() {
        return new BusinessException(ErrorCode.MEMBER_NOT_FOUND);
    }

    private AddressResponseDto toResponse(ShippingAddress address) {
        return AddressResponseDto.builder()
                .addressId(address.getAddressUuid())
                .userId(address.getMemberUuid())
                .recipientName(address.getRecipientName())
                .phoneNumber(address.getPhoneNumber())
                .addressLine(address.getAddressLine())
                .addressDetail(address.getAddressDetail())
                .city(address.getCity())
                .adminArea(address.getAdminArea())
                .postcode(address.getPostcode())
                .country(address.getCountry())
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
