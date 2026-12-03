package com.spark.user.address.repository;

import com.spark.user.address.entity.ShippingAddress;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ShippingAddressRepository extends JpaRepository<ShippingAddress, Long> {

    List<ShippingAddress> findByMemberUuidAndDeletedAtIsNullOrderByCreatedAtDesc(UUID memberUuid);

    List<ShippingAddress> findByMemberUuidAndDefaultAddressTrueAndDeletedAtIsNull(UUID memberUuid);

    long countByMemberUuidAndDeletedAtIsNull(UUID memberUuid);

    Optional<ShippingAddress> findByAddressUuidAndDeletedAtIsNull(UUID addressUuid);
}
