package com.example.docintel.conversation;

import java.util.List;
import java.util.UUID;

public record Answer(UUID conversationId, Status status, String answer, List<Reference> references) {
    public enum Status { ANSWERED, INSUFFICIENT_EVIDENCE, CONFLICTING_EVIDENCE }
    public record Reference(int citation, UUID documentId, String documentName, UUID chunkId,
            Integer page, Integer lineStart, Integer lineEnd, String excerpt) {}
}
