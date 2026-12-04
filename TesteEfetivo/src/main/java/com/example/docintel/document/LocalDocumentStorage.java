package com.example.docintel.document;

import com.example.docintel.shared.ApiException;
import com.example.docintel.shared.AppProperties;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

@Component
public class LocalDocumentStorage {
    private final Path root;
    private final long maxBytes;
    public record Staged(Path path, String sha256, long size) {}

    public LocalDocumentStorage(AppProperties properties) throws IOException {
        root = properties.dataDir().toAbsolutePath().normalize().resolve("documents");
        maxBytes = properties.maxFileBytes();
        Files.createDirectories(root.resolve("temporary"));
    }

    public Staged stage(MultipartFile file) throws IOException {
        Path temporary = Files.createTempFile(root.resolve("temporary"), "upload-", ".tmp");
        MessageDigest digest = sha256();
        long size = 0;
        try (InputStream input = file.getInputStream(); OutputStream output = Files.newOutputStream(temporary)) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) {
                size += count;
                if (size > maxBytes) throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "FILE_TOO_LARGE", "File exceeds 20 MB.");
                digest.update(buffer, 0, count);
                output.write(buffer, 0, count);
            }
            if (size == 0) throw new ApiException(HttpStatus.BAD_REQUEST, "EMPTY_FILE", "File is empty.");
        } catch (IOException | RuntimeException ex) {
            Files.deleteIfExists(temporary);
            throw ex;
        }
        return new Staged(temporary, HexFormat.of().formatHex(digest.digest()), size);
    }

    public String commit(Staged staged, UUID id) throws IOException {
        String name = id + ".bin";
        try {
            Files.move(staged.path(), resolve(name), StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(staged.path(), resolve(name));
        }
        return name;
    }

    public Path resolve(String name) {
        if (!name.matches("[0-9a-f-]{36}\\.bin")) throw new IllegalArgumentException("Invalid internal storage name.");
        return root.resolve(name);
    }

    public void discard(Staged staged) throws IOException { Files.deleteIfExists(staged.path()); }
    public void compensate(String name) throws IOException { Files.deleteIfExists(resolve(name)); }
    Path root() { return root; }

    public void validateContent(Staged staged, String type) throws IOException {
        byte[] head;
        try (InputStream input = Files.newInputStream(staged.path())) { head = input.readNBytes(8192); }
        if (type.equals("application/pdf")) {
            if (head.length < 5 || head[0] != '%' || head[1] != 'P' || head[2] != 'D' || head[3] != 'F' || head[4] != '-') {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PDF", "File does not have a PDF signature.");
            }
        } else {
            for (byte value : head) {
                int c = value & 0xff;
                if (c < 32 && c != 9 && c != 10 && c != 13 && c != 12) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_TXT", "TXT contains binary control bytes.");
                }
            }
        }
    }

    public static MessageDigest sha256() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException ex) { throw new IllegalStateException("SHA-256 unavailable."); }
    }
}
