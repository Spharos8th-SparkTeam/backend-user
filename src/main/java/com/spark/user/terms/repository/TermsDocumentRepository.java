package com.spark.user.terms.repository;

import com.spark.user.terms.entity.TermsDocument;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TermsDocumentRepository extends JpaRepository<TermsDocument, Long> {
}
