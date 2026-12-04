package com.example.docintel.processing;

import com.example.docintel.ai.AiGateway;
import com.example.docintel.document.DocumentRepository;
import com.example.docintel.document.LocalDocumentStorage;
import com.example.docintel.shared.ApiException;
import jakarta.annotation.PreDestroy;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class DocumentProcessor {
    private static final Logger LOG = LoggerFactory.getLogger(DocumentProcessor.class);
    private final DocumentRepository repository;
    private final LocalDocumentStorage storage;
    private final DocumentExtractor extractor;
    private final Chunker chunker;
    private final AiGateway ai;
    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(10), Thread.ofPlatform().name("document-worker-", 0).factory());

    public DocumentProcessor(DocumentRepository repository, LocalDocumentStorage storage,
            DocumentExtractor extractor, Chunker chunker, AiGateway ai) {
        this.repository = repository;
        this.storage = storage;
        this.extractor = extractor;
        this.chunker = chunker;
        this.ai = ai;
    }

    public void submit(UUID id) {
        try { executor.execute(() -> process(id)); }
        catch (RejectedExecutionException ex) { repository.fail(id, "PROCESSING_UNAVAILABLE", "Processing queue is unavailable."); }
    }

    public void process(UUID id) {
        long start = System.nanoTime();
        try {
            if (!repository.start(id)) return;
            var document = repository.find(id).orElseThrow();
            var extraction = extractor.extract(storage.resolve(document.storageName()), document.mediaType());
            List<TextChunk> chunks = chunker.split(extraction);
            repository.verifyConfiguration(ai.embeddingFingerprint(), null);
            List<float[]> vectors = new ArrayList<>();
            for (int offset = 0; offset < chunks.size(); offset += 16) {
                List<TextChunk> batch = chunks.subList(offset, Math.min(offset + 16, chunks.size()));
                List<float[]> embedded = ai.embed(batch.stream().map(TextChunk::content).toList());
                if (embedded.size() != batch.size()) throw new IllegalStateException("Provider returned an incomplete embedding batch.");
                vectors.addAll(embedded);
            }
            repository.complete(id, chunks, vectors, ai.embeddingFingerprint(), extraction.pages(), extraction.characters(), extraction.limitation());
            LOG.info("document={} state=READY elapsedMs={}", id, elapsed(start));
        } catch (ApiException ex) {
            repository.fail(id, ex.code(), ex.getMessage());
            LOG.warn("document={} state=FAILED code={} elapsedMs={}", id, ex.code(), elapsed(start));
        } catch (Exception ex) {
            repository.fail(id, "PROCESSING_FAILED", "Document processing failed.");
            LOG.error("document={} state=FAILED failureType={} elapsedMs={}", id, ex.getClass().getSimpleName(), elapsed(start));
        }
    }

    private long elapsed(long start) { return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start); }

    @PreDestroy
    public void stop() {
        executor.shutdownNow();
        try { executor.awaitTermination(5, TimeUnit.SECONDS); }
        catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
    }
}
