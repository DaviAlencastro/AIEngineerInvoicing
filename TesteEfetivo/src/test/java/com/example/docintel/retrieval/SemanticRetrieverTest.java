package com.example.docintel.retrieval;

import com.example.docintel.TestProperties;
import com.example.docintel.ai.AiGateway;
import com.example.docintel.document.DocumentRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SemanticRetrieverTest {
    private final DocumentRepository repository = mock(DocumentRepository.class);
    private final AiGateway ai = mock(AiGateway.class);
    private final SemanticRetriever retriever = new SemanticRetriever(repository, ai, TestProperties.at(Path.of("target/test")), new ObjectMapper());

    @Test void retrievesSemanticallyRelatedContentWithoutKeywordMatchAndFiltersUnrelatedVectors() {
        var related = chunk("Payment is due in 30 days.", new float[]{1, 0});
        var unrelated = chunk("Office paint is blue.", new float[]{0, 1});
        when(repository.readyChunks()).thenReturn(List.of(unrelated, related));
        when(ai.embeddingFingerprint()).thenReturn("a".repeat(64));
        when(ai.embed(List.of("How long do I have to settle the invoice?"))).thenReturn(List.of(new float[]{1, 0}));
        var matches = retriever.retrieve("How long do I have to settle the invoice?");
        assertThat(matches).hasSize(1);
        assertThat(matches.getFirst().chunk().id()).isEqualTo(related.id());
        assertThat(matches.getFirst().score()).isCloseTo(1, within(0.00001));
    }

    @Test void doesNotCallProviderWhenNoDocumentsAreReady() {
        when(repository.readyChunks()).thenReturn(List.of());
        assertThat(retriever.retrieve("Any question")).isEmpty();
        verifyNoInteractions(ai);
    }

    @Test void rejectsQueryEmbeddingDimensionMismatch() {
        when(repository.readyChunks()).thenReturn(List.of(chunk("Text", new float[]{1, 0})));
        when(ai.embed(anyList())).thenReturn(List.of(new float[]{1, 0, 0}));
        assertThatThrownBy(() -> retriever.retrieve("Question")).extracting("code").isEqualTo("INVALID_EMBEDDING_RESPONSE");
    }

    @Test void checksConfigurationBeforeRequestingEmbeddings() {
        when(repository.readyChunks()).thenReturn(List.of(chunk("Text", new float[]{1, 0})));
        doThrow(new com.example.docintel.shared.ApiException(org.springframework.http.HttpStatus.CONFLICT, "EMBEDDING_CONFIGURATION_MISMATCH", "Mismatch"))
                .when(repository).verifyConfiguration(any(), isNull());
        assertThatThrownBy(() -> retriever.retrieve("Question")).extracting("code").isEqualTo("EMBEDDING_CONFIGURATION_MISMATCH");
        verify(ai, never()).embed(anyList());
    }

    @Test void excludesMuchWeakerEvidenceWhileRetainingComparableCrossDocumentSources() {
        var strongest = chunk("Specific contract rule", new float[]{1, 0});
        var comparable = chunk("Comparable source", new float[]{0.9f, 0.43589f});
        var weak = chunk("General loosely related policy", new float[]{0.4f, 0.91652f});
        when(repository.readyChunks()).thenReturn(List.of(strongest, comparable, weak));
        when(ai.embed(anyList())).thenReturn(List.of(new float[]{1, 0}));
        var matches = retriever.retrieve("Specific question");
        assertThat(matches).hasSize(2);
        assertThat(matches.stream().map(match -> match.chunk().id())).containsExactly(strongest.id(), comparable.id());
    }

    private StoredChunk chunk(String content, float[] vector) {
        return new StoredChunk(UUID.randomUUID(), UUID.randomUUID(), "document.txt", content, null, 1, 1, vector);
    }
}
