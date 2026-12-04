package com.example.docintel.processing;

import com.example.docintel.shared.AppProperties;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class Chunker {
    private final int size;
    private final int overlap;

    public Chunker(AppProperties properties) {
        size = properties.chunkCharacters();
        overlap = properties.chunkOverlap();
        if (size < 1 || overlap < 0 || overlap >= size) throw new IllegalArgumentException("Invalid chunk configuration.");
    }

    public List<TextChunk> split(DocumentExtractor.Extraction extraction) {
        List<TextChunk> chunks = new ArrayList<>();
        for (var section : extraction.sections()) {
            String text = section.text();
            for (int start = 0; start < text.length();) {
                int end = Math.min(start + size, text.length());
                if (end < text.length() && Character.isHighSurrogate(text.charAt(end - 1))) end--;
                String content = text.substring(start, end);
                if (!content.isBlank()) {
                    Integer firstLine = section.page() == null ? lineAt(text, start) : null;
                    Integer lastLine = section.page() == null ? lineAt(text, end - 1) : null;
                    chunks.add(new TextChunk(UUID.randomUUID(), chunks.size(), content, section.page(), firstLine, lastLine));
                }
                if (end == text.length()) break;
                int next = Math.max(start + 1, end - overlap);
                if (Character.isLowSurrogate(text.charAt(next))) next++;
                start = next;
            }
        }
        return List.copyOf(chunks);
    }

    private int lineAt(String text, int position) {
        int line = 1;
        for (int i = 0; i < position; i++) if (text.charAt(i) == '\n') line++;
        return line;
    }

    // UTF-8 bytes are a conservative upper bound for byte-based tokenizers, not an exact token count.
    public static int estimatedTokens(String text) { return text.getBytes(StandardCharsets.UTF_8).length; }
}
