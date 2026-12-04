package com.example.docintel.document;

import com.example.docintel.processing.DocumentProcessor;
import com.example.docintel.shared.ApiException;
import com.example.docintel.shared.AppProperties;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class DocumentService {
    private static final Logger LOG = LoggerFactory.getLogger(DocumentService.class);
    private final DocumentRepository repository;
    private final LocalDocumentStorage storage;
    private final DocumentProcessor processor;
    private final AppProperties properties;
    public record Registration(boolean duplicate, DocumentRecord document) {}

    public DocumentService(DocumentRepository repository, LocalDocumentStorage storage, DocumentProcessor processor, AppProperties properties) {
        this.repository = repository;
        this.storage = storage;
        this.processor = processor;
        this.properties = properties;
    }

    public List<DocumentRecord> list() { return repository.list(); }

    public DocumentRecord get(UUID id) {
        return repository.find(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "DOCUMENT_NOT_FOUND", "Document not found."));
    }

    public synchronized Registration register(MultipartFile file) {
        String name = safeName(file.getOriginalFilename());
        String type = mediaType(name);
        if (file.getSize() > properties.maxFileBytes()) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "FILE_TOO_LARGE", "File exceeds 20 MB.");
        }
        LocalDocumentStorage.Staged staged = null;
        String committed = null;
        boolean registered = false;
        try {
            staged = storage.stage(file);
            var existing = repository.findHash(staged.sha256());
            if (existing.isPresent()) return new Registration(true, existing.get());
            storage.validateContent(staged, type);
            if (repository.count() >= properties.maxDocuments()) {
                throw new ApiException(HttpStatus.CONFLICT, "DOCUMENT_LIMIT_REACHED", "At most 10 documents can be registered, including failed documents.");
            }
            UUID id = UUID.randomUUID();
            committed = storage.commit(staged, id);
            DocumentRecord document;
            try {
                document = repository.insert(id, name, type, staged.size(), staged.sha256(), committed);
                registered = true;
            } catch (DuplicateKeyException ex) {
                var duplicate = repository.findHash(staged.sha256());
                if (duplicate.isPresent()) return new Registration(true, duplicate.get());
                throw ex;
            }
            processor.submit(id);
            LOG.info("document={} state=PENDING", id);
            return new Registration(false, document);
        } catch (IOException ex) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "STORAGE_ERROR", "Could not persist the document.");
        } finally {
            try {
                if (staged != null) storage.discard(staged);
                if (!registered && committed != null) storage.compensate(committed);
            } catch (IOException ex) {
                LOG.error("storage compensation failed; manual reconciliation may be required");
            }
        }
    }

    private String safeName(String original) {
        if (original == null || original.isBlank()) throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILENAME", "Filename is required.");
        String normalized = original.replace('\\', '/');
        String name = normalized.substring(normalized.lastIndexOf('/') + 1);
        if (name.isBlank() || name.length() > 255 || name.chars().anyMatch(Character::isISOControl)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILENAME", "Invalid filename.");
        }
        return name;
    }

    private String mediaType(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".pdf")) return "application/pdf";
        if (lower.endsWith(".txt")) return "text/plain";
        throw new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_DOCUMENT_TYPE", "Only PDF and TXT are supported.");
    }
}
