package com.example.docintel.shared;

import java.nio.file.Path;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app")
public record AppProperties(Path dataDir, int maxDocuments, long maxFileBytes, int maxPages,
        int maxCharacters, int chunkCharacters, int chunkOverlap, int retrievalTopK,
        double retrievalMinScore, double retrievalRelativeScore, int evidenceTokenBudget, int historyTokenBudget,
        int questionMaxCharacters, int maxConversations, Duration conversationTtl,
        int maxHistoryTurns, Ai ai) {
    public record Ai(String baseUrl, String apiKey, String chatModel, String embeddingModel,
            String chatPath, String embeddingsPath, Duration timeout, Double temperature,
            Integer maxTokens, Integer maxCompletionTokens) {
        @Override
        public String toString() { return "Ai[configuration redacted]"; }
    }
}
