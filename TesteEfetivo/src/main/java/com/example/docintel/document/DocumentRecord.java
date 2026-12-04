package com.example.docintel.document;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.time.OffsetDateTime;
import java.util.UUID;

public record DocumentRecord(UUID id, String name, String mediaType, long byteSize,
        String sha256, @JsonIgnore String storageName, State state, OffsetDateTime createdAt,
        OffsetDateTime updatedAt, Integer pageCount, Integer characterCount, String limitation,
        String failureCode, String failureMessage) {
    public enum State { PENDING, PROCESSING, READY, FAILED }
}
