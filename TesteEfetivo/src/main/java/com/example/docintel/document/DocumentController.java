package com.example.docintel.document;

import com.example.docintel.shared.ApiException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/documents")
public class DocumentController {
    private final DocumentService documents;
    public record UploadResult(int index, int status, Boolean duplicate, DocumentRecord document, UploadError error) {}
    public record UploadError(String code, String message) {}
    public record BatchUpload(List<UploadResult> results) {}

    public DocumentController(DocumentService documents) { this.documents = documents; }

    @GetMapping
    public List<DocumentRecord> list() { return documents.list(); }

    @GetMapping("/{id}")
    public DocumentRecord get(@PathVariable UUID id) { return documents.get(id); }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> upload(@RequestParam("files") List<MultipartFile> files) {
        if (files.isEmpty() || files.size() > 10) throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_BATCH_SIZE", "Provide between 1 and 10 files.");
        if (files.size() == 1) {
            var registration = documents.register(files.getFirst());
            return ResponseEntity.status(registration.duplicate() ? HttpStatus.OK : HttpStatus.ACCEPTED).body(registration);
        }
        List<UploadResult> results = new ArrayList<>();
        for (int i = 0; i < files.size(); i++) {
            try {
                var registration = documents.register(files.get(i));
                results.add(new UploadResult(i, registration.duplicate() ? 200 : 202, registration.duplicate(), registration.document(), null));
            } catch (ApiException ex) {
                results.add(new UploadResult(i, ex.status().value(), null, null, new UploadError(ex.code(), ex.getMessage())));
            }
        }
        return ResponseEntity.ok(new BatchUpload(List.copyOf(results)));
    }
}
