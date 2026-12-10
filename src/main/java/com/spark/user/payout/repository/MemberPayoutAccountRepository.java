package com.spark.user.payout.repository;

import com.spark.user.payout.entity.MemberPayoutAccount;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MemberPayoutAccountRepository extends JpaRepository<MemberPayoutAccount, Long> {

    Optional<MemberPayoutAccount> findByExternalAccountId(String externalAccountId);

    Optional<MemberPayoutAccount> findByAccountUuid(UUID accountUuid);

    List<MemberPayoutAccount> findByMemberUuid(UUID memberUuid);
}
