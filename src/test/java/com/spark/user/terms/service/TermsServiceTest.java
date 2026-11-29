package com.spark.user.terms.service;

import com.spark.user.terms.entity.TermsDocument;
import com.spark.user.terms.repository.TermsDocumentRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TermsServiceTest {

    @Test
    void keepsLatestEffectiveDocumentPerCode() {
        TermsDocument olderService = document("SERVICE", 1L, LocalDateTime.of(2026, 1, 1, 0, 0), true);
        TermsDocument newerService = document("SERVICE", 5L, LocalDateTime.of(2026, 6, 1, 0, 0), true);
        TermsDocument marketing = document("MARKETING", 4L, LocalDateTime.of(2026, 1, 1, 0, 0), false);
        TermsDocument future = document("FUTURE", 6L, LocalDateTime.of(2027, 1, 1, 0, 0), true);
        TermsDocumentRepository repository = mock(TermsDocumentRepository.class);
        when(repository.findAll()).thenReturn(List.of(olderService, newerService, marketing, future));
        TermsService termsService = new TermsService(
                providerOf(repository),
                Clock.fixed(Instant.parse("2026-11-29T00:00:00Z"), ZoneOffset.UTC));

        List<TermsDocument> current = termsService.findCurrentDocuments();

        assertThat(current).extracting(TermsDocument::getTermsCode).containsExactly("MARKETING", "SERVICE");
        assertThat(current.get(1).getTermsDocumentId()).isEqualTo(5L);
    }

    private static TermsDocument document(
            String code,
            Long id,
            LocalDateTime effectiveAt,
            boolean required) {
        TermsDocument document = mock(TermsDocument.class);
        when(document.getTermsCode()).thenReturn(code);
        when(document.getTermsDocumentId()).thenReturn(id);
        when(document.getEffectiveAt()).thenReturn(effectiveAt);
        when(document.isRequiredFlag()).thenReturn(required);
        return document;
    }

    private static <T> ObjectProvider<T> providerOf(T value) {
        @SuppressWarnings("unchecked")
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(value);
        return provider;
    }
}
