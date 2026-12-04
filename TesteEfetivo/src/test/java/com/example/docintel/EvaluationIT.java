package com.example.docintel;

import com.example.docintel.conversation.*;
import com.example.docintel.document.DocumentService;
import com.example.docintel.document.DocumentRecord;
import com.example.docintel.retrieval.SemanticRetriever;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import static org.assertj.core.api.Assertions.*;

/** Opt-in only: excluded from ordinary Maven test naming conventions. */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "RUN_REAL_EVALUATION", matches = "true")
class EvaluationIT {
    private static final Path DATA = Path.of("target", "evaluation-" + UUID.randomUUID()).toAbsolutePath();
    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) {
        registry.add("app.data-dir", DATA::toString);
        registry.add("spring.datasource.url", () -> "jdbc:h2:file:" + DATA.resolve("database/intelligence") + ";DB_CLOSE_ON_EXIT=FALSE");
        // The caller may calibrate the threshold; it is never silently disabled by the evaluation.
    }
    @Autowired DocumentService documents;
    @Autowired ConversationService conversations;
    @Autowired SemanticRetriever retrieval;
    @Autowired ObjectMapper json;

    record Case(String id, String conversation, String question, String retrievalQuestion, Answer.Status expectedStatus,
            List<String> expectedDocuments, List<String> expectedEvidence, String expectedAnswer) {}
    record Manifest(boolean reviewedByUser, List<String> documents, List<Case> cases) {}
    record Retrieved(UUID documentId, String documentName, UUID chunkId, double score, String excerpt) {}
    record Result(Case expected, List<Retrieved> retrieved, Answer actual, String errorCode,
            boolean statusMatches, boolean expectedDocumentsCited, boolean expectedEvidenceRetrieved,
            String manualGroundingReview) {}
    record Report(Instant createdAt, boolean reviewedByUser, String chatModel, String embeddingModel, List<Result> results) {}

    @Test void evaluatesFiveCasesAndWritesPrivateReviewReport() throws Exception {
        Path manifestPath = Path.of(System.getenv().getOrDefault("EVALUATION_MANIFEST", "evaluation/synthetic.json")).toAbsolutePath();
        Manifest manifest = json.readValue(Files.readString(manifestPath), Manifest.class);
        assertThat(manifest.cases()).hasSize(5);
        assertThat(manifest.documents()).hasSizeBetween(1, 10);
        for (String relative : manifest.documents()) {
            Path file = manifestPath.getParent().resolve(relative).normalize();
            var registration = documents.register(new MockMultipartFile("files", file.getFileName().toString(), null, Files.readAllBytes(file)));
            UUID id = registration.document().id();
            Awaitility.await().atMost(java.time.Duration.ofMinutes(3)).pollInterval(java.time.Duration.ofMillis(200))
                    .until(() -> { var state = documents.get(id).state(); return state == DocumentRecord.State.READY || state == DocumentRecord.State.FAILED; });
            assertThat(documents.get(id).state()).withFailMessage("Processing failed: %s", documents.get(id).failureCode()).isEqualTo(DocumentRecord.State.READY);
        }
        List<Result> results = new ArrayList<>();
        Map<String, UUID> groups = new HashMap<>();
        for (Case test : manifest.cases()) {
            UUID conversationId = groups.computeIfAbsent(test.conversation(), key -> conversations.create().conversationId());
            List<Retrieved> retrieved = new ArrayList<>();
            try {
                String searchQuestion = test.retrievalQuestion() == null ? test.question() : test.retrievalQuestion();
                retrieved = retrieval.retrieve(searchQuestion).stream().map(match -> new Retrieved(match.chunk().documentId(), match.chunk().documentName(), match.chunk().id(), match.score(), match.chunk().content())).toList();
                Answer answer = conversations.ask(conversationId, test.question());
                var names = answer.references().stream().map(Answer.Reference::documentName).toList();
                String text = retrieved.stream().map(Retrieved::excerpt).collect(java.util.stream.Collectors.joining("\n"));
                boolean evidenceFound = test.expectedEvidence().stream().allMatch(term -> text.toLowerCase(java.util.Locale.ROOT).contains(term.toLowerCase(java.util.Locale.ROOT)));
                results.add(new Result(test, retrieved, answer, null, answer.status() == test.expectedStatus(), names.containsAll(test.expectedDocuments()), evidenceFound, "PENDING_USER_REVIEW"));
            } catch (com.example.docintel.shared.ApiException ex) {
                results.add(new Result(test, retrieved, null, ex.code(), false, false, false, "PENDING_USER_REVIEW"));
            }
        }
        Path report = Path.of("evaluation/results", "report-" + UUID.randomUUID() + ".json");
        Files.createDirectories(report.getParent());
        json.writerWithDefaultPrettyPrinter().writeValue(report.toFile(), new Report(Instant.now(), manifest.reviewedByUser(),
                System.getenv("LLM_MODEL"), System.getenv("EMBEDDING_MODEL"), results));
        System.out.println("Private evaluation report: " + report);
        long matched = results.stream().filter(r -> r.statusMatches() && r.expectedDocumentsCited() && r.expectedEvidenceRetrieved()).count();
        System.out.println("Automated expectations matched: " + matched + "/5; factual grounding still requires user review.");
        long providerErrors = results.stream().filter(r -> r.errorCode() != null).count();
        assertThat(providerErrors).withFailMessage("Evaluation had %d provider/validation errors; inspect the private report.", providerErrors).isZero();
        // A report can be generated before acceptance, but only a user-reviewed manifest gates quality.
        if (manifest.reviewedByUser()) assertThat(matched).isEqualTo(5);
    }
}
