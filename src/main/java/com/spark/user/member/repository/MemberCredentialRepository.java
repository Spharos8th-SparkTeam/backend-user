package com.spark.user.member.repository;

import com.spark.user.member.entity.MemberCredential;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface MemberCredentialRepository extends JpaRepository<MemberCredential, UUID> {
}
