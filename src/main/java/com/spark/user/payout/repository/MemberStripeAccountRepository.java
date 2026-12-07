package com.spark.user.payout.repository;

import com.spark.user.payout.entity.MemberStripeAccount;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface MemberStripeAccountRepository extends JpaRepository<MemberStripeAccount, Long> {

    Optional<MemberStripeAccount> findByMemberUuid(UUID memberUuid);
}
