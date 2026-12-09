package com.spark.user.address.entity;

import com.spark.user.common.entity.BaseEntity;
import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.Locale;
import java.util.UUID;

@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "shipping_address")
public class ShippingAddress extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long shippingAddressId;

    // API addressId는 Long id가 아니라 address_uuid다.
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "address_uuid", nullable = false, unique = true, length = 36)
    private UUID addressUuid;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "member_uuid", nullable = false, length = 36)
    private UUID memberUuid;

    @Column(name = "recipient_name", nullable = false, length = 100)
    private String recipientName;

    @Column(name = "phone_number", nullable = false, length = 30)
    private String phoneNumber;

    @Column(name = "address_line", nullable = false, length = 255)
    private String addressLine;

    @Column(name = "address_detail", nullable = true, length = 150)
    private String addressDetail;

    @Column(name = "city", nullable = false, length = 100)
    private String city;

    @Column(name = "admin_area", nullable = false, length = 50)
    private String adminArea;

    @Column(name = "postcode", nullable = false, length = 20)
    private String postcode;

    // 영문 2자를 저장 전에 대문자로 맞춘다. US만 받지 않는다.
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "country", nullable = false, length = 2)
    private String country;

    @Column(name = "is_default", nullable = false)
    private boolean defaultAddress;

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;

    public static ShippingAddress create(
            UUID memberUuid,
            String recipientName,
            String phoneNumber,
            String addressLine,
            String addressDetail,
            String city,
            String adminArea,
            String postcode,
            String country,
            boolean defaultAddress) {
        ShippingAddress address = new ShippingAddress();
        address.addressUuid = UUID.randomUUID();
        address.memberUuid = memberUuid;
        address.recipientName = requiredText(recipientName, 100);
        address.phoneNumber = requiredText(phoneNumber, 30);
        address.addressLine = requiredText(addressLine, 255);
        address.addressDetail = optionalDetail(addressDetail);
        address.city = requiredText(city, 100);
        address.adminArea = requiredText(adminArea, 50);
        address.postcode = requiredText(postcode, 20);
        address.country = requiredCountry(country);
        address.defaultAddress = defaultAddress;
        return address;
    }

    public void clearDefault() {
        this.defaultAddress = false;
    }

    public void markDefault() {
        this.defaultAddress = true;
    }

    public void change(
            String recipientName,
            String phoneNumber,
            String addressLine,
            String addressDetail,
            String city,
            String adminArea,
            String postcode,
            String country) {
        if (recipientName != null) {
            this.recipientName = requiredText(recipientName, 100);
        }
        if (phoneNumber != null) {
            this.phoneNumber = requiredText(phoneNumber, 30);
        }
        if (addressLine != null) {
            this.addressLine = requiredText(addressLine, 255);
        }
        if (addressDetail != null) {
            this.addressDetail = optionalDetail(addressDetail);
        }
        if (city != null) {
            this.city = requiredText(city, 100);
        }
        if (adminArea != null) {
            this.adminArea = requiredText(adminArea, 50);
        }
        if (postcode != null) {
            this.postcode = requiredText(postcode, 20);
        }
        if (country != null) {
            this.country = requiredCountry(country);
        }
    }

    private static String optionalDetail(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        if (value.length() > 150) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        return value;
    }

    private static String requiredCountry(String value) {
        if (value == null || value.isBlank() || !value.matches("[A-Za-z]{2}")) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        return value.toUpperCase(Locale.ROOT);
    }

    private static String requiredText(String value, int maxLength) {
        if (value == null || value.isBlank() || value.length() > maxLength) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        return value;
    }

    // 스키마 규칙: 기본 배송지는 삭제하지 않는다. 삭제 API가 생기면 이 경로를 쓴다.
    public void markDeleted(LocalDateTime deletedAt) {
        if (defaultAddress) {
            throw new BusinessException(ErrorCode.DEFAULT_ADDRESS_NOT_DELETABLE);
        }
        this.deletedAt = deletedAt;
    }
}
