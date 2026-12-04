package com.example.docintel.retrieval;

import com.example.docintel.ai.AiGateway;
import com.example.docintel.document.DocumentRepository;
import com.example.docintel.processing.Chunker;
import com.example.docintel.shared.AppProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class SemanticRetriever {
    public record Match(StoredChunk chunk, double score) {}
    private final DocumentRepository repository;
    private final AiGateway ai;
    private final AppProperties properties;
    private final ObjectMapper json;

    public SemanticRetriever(DocumentRepository repository, AiGateway ai, AppProperties properties, ObjectMapper json) {
        this.repository = repository;
        this.ai = ai;
        this.properties = properties;
        this.json = json;
        if (properties.retrievalRelativeScore() < 0 || properties.retrievalRelativeScore() > 1
                || properties.retrievalMinScore() < 0 || properties.retrievalMinScore() > 1
                || properties.retrievalTopK() < 1 || properties.evidenceTokenBudget() < 1) {
            throw new IllegalArgumentException("Invalid retrieval limits.");
        }
    }

    public List<Match> retrieve(String query) {
        List<StoredChunk> chunks = repository.readyChunks();
        if (chunks.isEmpty()) return List.of();
        repository.verifyConfiguration(ai.embeddingFingerprint(), null);
        List<float[]> vectors = ai.embed(List.of(query));
        if (vectors.size() != 1) throw new IllegalStateException("Invalid query embedding batch.");
        float[] queryVector = vectors.getFirst();
        DocumentRepository.validateVector(queryVector, chunks.getFirst().embedding().length);
        repository.verifyConfiguration(ai.embeddingFingerprint(), queryVector.length);
        List<Match> ranked = chunks.stream().map(chunk -> new Match(chunk, cosine(queryVector, chunk.embedding())))
                .filter(match -> match.score() >= properties.retrievalMinScore())
                .sorted(Comparator.comparingDouble(Match::score).reversed().thenComparing(match -> match.chunk().id()))
                .toList();
        double cutoff = ranked.isEmpty() ? 1 : Math.max(properties.retrievalMinScore(),
                ranked.getFirst().score() * properties.retrievalRelativeScore());
        int remaining = properties.evidenceTokenBudget();
        List<Match> selected = new ArrayList<>();
        for (Match match : ranked) {
            if (match.score() < cutoff) break;
            int cost = evidenceCost(match.chunk());
            if (cost <= remaining) {
                selected.add(match);
                remaining -= cost;
            }
            if (selected.size() == properties.retrievalTopK()) break;
        }
        return List.copyOf(selected);
    }

    private int evidenceCost(StoredChunk chunk) {
        try {
            var fields = new java.util.LinkedHashMap<String, Object>();
            fields.put("chunkId", chunk.id()); fields.put("documentName", chunk.documentName());
            fields.put("page", chunk.page()); fields.put("lineStart", chunk.lineStart()); fields.put("lineEnd", chunk.lineEnd());
            fields.put("text", chunk.content());
            return Chunker.estimatedTokens(json.writeValueAsString(fields)) + 64;
        } catch (JsonProcessingException ex) { throw new IllegalStateException("Could not budget retrieved evidence."); }
    }

    public static double cosine(float[] a, float[] b) {
        if (a.length != b.length) throw new IllegalArgumentException("Embedding dimensions differ.");
        double product = 0, normA = 0, normB = 0;
        for (int i = 0; i < a.length; i++) {
            product += (double) a[i] * b[i];
            normA += (double) a[i] * a[i];
            normB += (double) b[i] * b[i];
        }
        if (normA == 0 || normB == 0) throw new IllegalArgumentException("Zero embedding vector.");
        return product / (Math.sqrt(normA) * Math.sqrt(normB));
    }
}
