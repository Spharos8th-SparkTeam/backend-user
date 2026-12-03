package com.spark.user.account.repository;

import com.spark.user.account.entity.PayoutAccount;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PayoutAccountRepository extends JpaRepository<PayoutAccount, Long> {

    List<PayoutAccount> findByMemberUuidAndDeletedAtIsNullOrderByCreatedAtDesc(UUID memberUuid);

    List<PayoutAccount> findByMemberUuidAndDefaultAccountTrueAndDeletedAtIsNull(UUID memberUuid);

    Optional<PayoutAccount> findByAccountUuidAndDeletedAtIsNull(UUID accountUuid);
}
