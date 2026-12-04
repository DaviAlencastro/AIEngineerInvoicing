package com.example.docintel.retrieval;

import java.util.UUID;

public record StoredChunk(UUID id, UUID documentId, String documentName, String content,
        Integer page, Integer lineStart, Integer lineEnd, float[] embedding) {}
