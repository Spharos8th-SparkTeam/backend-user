package com.spark.user.terms.service;

import com.spark.user.terms.dto.response.TermsResponseDto;
import com.spark.user.terms.entity.TermsDocument;
import com.spark.user.terms.repository.TermsDocumentRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class TermsService {

    private final ObjectProvider<TermsDocumentRepository> termsDocuments;
    private final Clock clock;

    public TermsService(ObjectProvider<TermsDocumentRepository> termsDocuments, Clock clock) {
        this.termsDocuments = termsDocuments;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<TermsResponseDto> getTerms() {
        return findCurrentDocuments().stream()
                .map(TermsService::toResponse)
                .toList();
    }

    // 코드별로 지금 시행 중인 버전만 남긴다. 가입 화면은 이 목록으로 동의를 받는다.
    @Transactional(readOnly = true)
    public List<TermsDocument> findCurrentDocuments() {
        LocalDateTime now = LocalDateTime.now(clock);
        Map<String, TermsDocument> currentByCode = new LinkedHashMap<>();
        List<TermsDocument> documents = new ArrayList<>(documents().findAll());
        documents.stream()
                .filter(document -> !document.getEffectiveAt().isAfter(now))
                .sorted(Comparator.comparing(TermsDocument::getEffectiveAt)
                        .thenComparing(TermsDocument::getTermsDocumentId))
                .forEach(document -> currentByCode.put(document.getTermsCode(), document));
        return currentByCode.values().stream()
                .sorted(Comparator.comparing(TermsDocument::getTermsDocumentId))
                .toList();
    }

    private TermsDocumentRepository documents() {
        TermsDocumentRepository repository = termsDocuments.getIfAvailable();
        if (repository == null) {
            throw new IllegalStateException("약관 저장소가 없습니다. local 또는 dev 프로필이 필요합니다.");
        }
        return repository;
    }

    private static TermsResponseDto toResponse(TermsDocument document) {
        return TermsResponseDto.builder()
                .termsId(document.getTermsUuid())
                .termsCode(document.getTermsCode())
                .versionLabel(document.getVersionLabel())
                .title(document.getTitle())
                .contentUrl(document.getContentUrl())
                .required(document.isRequiredFlag())
                .effectiveAt(document.getEffectiveAt())
                .build();
    }
}
