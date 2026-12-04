package com.example.docintel.processing;

import java.util.UUID;

public record TextChunk(UUID id, int ordinal, String content, Integer page, Integer lineStart, Integer lineEnd) {}
