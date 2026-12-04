package com.example.docintel;

import com.example.docintel.ai.AiGateway;
import com.example.docintel.document.*;
import com.example.docintel.processing.*;
import com.example.docintel.retrieval.SemanticRetriever;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class DocumentIntegrationTest {
    private static final Path DATA = Path.of("target", "integration-" + UUID.randomUUID()).toAbsolutePath();
    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) {
        registry.add("app.data-dir", DATA::toString);
        registry.add("spring.datasource.url", () -> "jdbc:h2:mem:integration;DB_CLOSE_DELAY=-1");
        registry.add("app.evidence-token-budget", () -> "16000");
    }
    @Autowired DocumentService documents;
    @Autowired DocumentRepository repository;
    @Autowired LocalDocumentStorage storage;
    @Autowired DocumentExtractor extractor;
    @Autowired Chunker chunker;
    @Autowired SemanticRetriever retriever;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @MockitoBean AiGateway ai;
    @MockitoBean DocumentProcessor processor;

    @BeforeEach void setup() {
        jdbc.update("DELETE FROM chunks"); jdbc.update("DELETE FROM documents"); jdbc.update("DELETE FROM embedding_configuration");
        reset(ai, processor);
        when(ai.embeddingFingerprint()).thenReturn("a".repeat(64));
        when(ai.embed(anyList())).thenAnswer(call -> ((List<?>) call.getArgument(0)).stream().map(item -> new float[]{1, 0}).toList());
    }

    @Test void registersDeduplicatesAndQueriesWithoutExposingStorage() throws Exception {
        var first = documents.register(txt("contract.txt", "Payment is due in 30 days."));
        var duplicate = documents.register(txt("renamed.txt", "Payment is due in 30 days."));
        assertThat(first.duplicate()).isFalse(); assertThat(duplicate.duplicate()).isTrue();
        assertThat(duplicate.document().id()).isEqualTo(first.document().id());
        assertThat(repository.count()).isEqualTo(1);
        mvc.perform(get("/api/documents/" + first.document().id())).andExpect(status().isOk())
                .andExpect(jsonPath("state").value("PENDING")).andExpect(jsonPath("storageName").doesNotExist());
    }

    @Test void duplicateUploadsAreSafeUnderConcurrency() throws Exception {
        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            var tasks = java.util.stream.IntStream.range(0, 5).<java.util.concurrent.Callable<DocumentService.Registration>>mapToObj(i -> () -> documents.register(txt("copy" + i + ".txt", "Same original bytes"))).toList();
            var results = workers.invokeAll(tasks);
            int created = 0;
            for (var result : results) if (!result.get().duplicate()) created++;
            assertThat(created).isEqualTo(1);
            assertThat(repository.count()).isEqualTo(1);
        }
    }

    @Test void processesToReadyAndRetrievesOnlyReadyChunks() {
        var registration = documents.register(txt("contract.txt", "Payment is due in 30 days."));
        assertThat(retriever.retrieve("How long do I have to settle the invoice?")).isEmpty();
        process(registration.document().id());
        assertThat(documents.get(registration.document().id()).state()).isEqualTo(DocumentRecord.State.READY);
        assertThat(retriever.retrieve("How long do I have to settle the invoice?")).hasSize(1);
        assertThat(repository.readyChunks().getFirst().lineStart()).isEqualTo(1);
    }

    @Test void failureDoesNotCorruptPreviouslyProcessedData() {
        var good = documents.register(txt("good.txt", "Payment is due in 30 days.")); process(good.document().id());
        var bad = documents.register(txt("bad.txt", "Another document."));
        when(ai.embed(anyList())).thenThrow(new com.example.docintel.shared.ApiException(org.springframework.http.HttpStatus.BAD_GATEWAY, "PROVIDER_UNAVAILABLE", "Provider unavailable."));
        process(bad.document().id());
        assertThat(documents.get(bad.document().id()).state()).isEqualTo(DocumentRecord.State.FAILED);
        assertThat(documents.get(good.document().id()).state()).isEqualTo(DocumentRecord.State.READY);
        assertThat(repository.readyChunks()).hasSize(1);
    }

    @Test void rejectsIncompatibleAndInvalidVectorsAtomically() {
        var first = documents.register(txt("first.txt", "First text")); process(first.document().id());
        var second = documents.register(txt("second.txt", "Second text"));
        when(ai.embeddingFingerprint()).thenReturn("b".repeat(64)); process(second.document().id());
        assertThat(documents.get(second.document().id()).failureCode()).isEqualTo("EMBEDDING_CONFIGURATION_MISMATCH");
        assertThat(repository.readyChunks()).hasSize(1);
        assertThatThrownBy(() -> DocumentRepository.validateVector(new float[]{Float.NaN}, 1)).extracting("code").isEqualTo("INVALID_EMBEDDING_RESPONSE");
    }

    @Test void rollsBackChunksWhenCompletionCannotTransitionState() {
        var registration = documents.register(txt("pending.txt", "Text"));
        var chunk = new TextChunk(UUID.randomUUID(), 0, "Text", null, 1, 1);
        assertThatThrownBy(() -> repository.complete(registration.document().id(), List.of(chunk), List.of(new float[]{1, 0}), "a".repeat(64), 0, 4, null)).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM chunks", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM embedding_configuration", Integer.class)).isZero();
    }

    @Test void enforcesCapacityButStillRecognizesDuplicates() {
        for (int i = 0; i < 10; i++) documents.register(txt("doc" + i + ".txt", "Text " + i));
        assertThat(documents.register(txt("duplicate.txt", "Text 0")).duplicate()).isTrue();
        assertThatThrownBy(() -> documents.register(txt("extra.txt", "Extra text"))).extracting("code").isEqualTo("DOCUMENT_LIMIT_REACHED");
        assertThat(repository.count()).isEqualTo(10);
    }

    @Test void validatesContentAndBatchResults() throws Exception {
        mvc.perform(multipart("/api/documents").file(txt("valid.txt", "Valid text"))
                        .file(txt("invalid.pdf", "Not a PDF")))
                .andExpect(status().isOk()).andExpect(jsonPath("results[0].status").value(202))
                .andExpect(jsonPath("results[1].error.code").value("INVALID_PDF"));
        assertThat(repository.count()).isEqualTo(1);
        mvc.perform(multipart("/api/documents").file(txt("empty.txt", ""))).andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/documents").file(txt("unsupported.csv", "Text"))).andExpect(status().isUnsupportedMediaType());
    }

    @Test void returnsTraceableGroundedAnswerThroughRest() throws Exception {
        var registration = documents.register(txt("contract.txt", "Payment is due in 30 days.")); process(registration.document().id());
        var chunk = repository.readyChunks().getFirst();
        when(ai.generate(anyString(), anyString())).thenReturn("{\"status\":\"ANSWERED\",\"message\":\"\",\"statements\":[{\"text\":\"Payment is due in 30 days.\",\"chunkIds\":[\"" + chunk.id() + "\"]}]}");
        String body = mvc.perform(post("/api/conversations")).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = new com.fasterxml.jackson.databind.ObjectMapper().readTree(body).get("conversationId").asText();
        mvc.perform(post("/api/conversations/" + id + "/questions").contentType("application/json").content("{\"question\":\"When is payment due?\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("status").value("ANSWERED"))
                .andExpect(jsonPath("references[0].documentName").value("contract.txt"))
                .andExpect(jsonPath("references[0].lineStart").value(1));
        mvc.perform(get("/api/conversations/" + id)).andExpect(jsonPath("turns[0].question").value("When is payment due?"));
    }

    @Test void marksInterruptedDocumentsFailedWithoutRetrying() {
        var pending = documents.register(txt("pending.txt", "Pending text"));
        var processing = documents.register(txt("processing.txt", "Processing text")); repository.start(processing.document().id());
        assertThat(repository.interruptUnfinished()).isEqualTo(2);
        assertThat(documents.get(pending.document().id()).failureCode()).isEqualTo("PROCESSING_INTERRUPTED");
        assertThat(documents.get(processing.document().id()).failureCode()).isEqualTo("PROCESSING_INTERRUPTED");
        assertThat(documents.register(txt("again.txt", "Pending text")).duplicate()).isTrue();
    }

    @Test void malformedRequestsHaveSafeErrorsAndRequestIds() throws Exception {
        mvc.perform(get("/api/documents/not-a-uuid")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("code").value("INVALID_REQUEST")).andExpect(header().exists("X-Request-Id"));
        mvc.perform(get("/api/documents/" + UUID.randomUUID())).andExpect(status().isNotFound());
    }

    private void process(UUID id) {
        DocumentProcessor worker = new DocumentProcessor(repository, storage, extractor, chunker, ai);
        try { worker.process(id); } finally { worker.stop(); }
    }
    private MockMultipartFile txt(String name, String text) { return new MockMultipartFile("files", name, "text/plain", text.getBytes(StandardCharsets.UTF_8)); }
}
