package com.example.docintel.document;

import java.io.IOException;
import java.nio.file.Files;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.stereotype.Component;

@Component
public class StartupReconciliation implements SmartInitializingSingleton {
    private static final Logger LOG = LoggerFactory.getLogger(StartupReconciliation.class);
    private final DocumentRepository repository;
    private final LocalDocumentStorage storage;

    public StartupReconciliation(DocumentRepository repository, LocalDocumentStorage storage) {
        this.repository = repository;
        this.storage = storage;
    }

    @Override
    public void afterSingletonsInstantiated() {
        try { reconcile(); }
        catch (IOException ex) { throw new java.io.UncheckedIOException("Could not inspect local document storage.", ex); }
    }

    private void reconcile() throws IOException {
        int interrupted = repository.interruptUnfinished();
        if (interrupted > 0) LOG.warn("Interrupted documents marked FAILED: {}", interrupted);
        var documents = repository.list();
        for (var document : documents) {
            if (!Files.isRegularFile(storage.resolve(document.storageName()))) {
                repository.fail(document.id(), "ORIGINAL_FILE_MISSING", "Original file is missing from local storage.");
                LOG.error("document={} original file missing", document.id());
            }
        }
        Set<String> known = documents.stream().map(DocumentRecord::storageName).collect(Collectors.toSet());
        var root = storage.root();
        try (var files = Files.list(root)) {
            long orphanCount = files.filter(Files::isRegularFile).filter(path -> !known.contains(path.getFileName().toString())).count();
            if (orphanCount > 0) LOG.warn("Unregistered storage files detected: {}; manual reconciliation required", orphanCount);
        }
        try (var files = Files.list(root.resolve("temporary"))) {
            long temporaryCount = files.count();
            if (temporaryCount > 0) LOG.warn("Temporary storage files detected: {}; manual reconciliation required", temporaryCount);
        }
    }
}
